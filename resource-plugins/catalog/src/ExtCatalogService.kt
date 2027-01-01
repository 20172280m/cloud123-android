package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.ResourceSourcePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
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
    FOLLOWING("following", "关注"),
    RECOMMEND("recommend", "推荐"),
    RANKING("ranking", "排行榜"),
    DISCOVER("discover", "全部"),
    SEARCH("search", "搜索"),
}

enum class ExtSearchScope(val id: String, val label: String) {
    MOVIES("movies", "影片"),
    ACTORS("actors", "女优"),
    MAGNETS("magnets", "磁力"),
    MAKER("maker", "片商"),
    DIRECTOR("director", "导演"),
    SERIES("series", "系列"),
    CODE("code", "番号"),
    LIST("list", "清单"),
    DOWNLOAD("download", "可下载"),
    SUBTITLED("cnsub", "含字幕"),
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

private val minuteFormat = Regex("""(\d{1,6})\s*(?:分钟|分鐘|分|mins?|minutes?)?""", RegexOption.IGNORE_CASE)
private val hourFormat = Regex("""(\d{1,3})\s*(?:小时|小時|h(?:ours?)?)\s*(?:(\d{1,2})\s*(?:分钟|分鐘|分|m(?:in)?)?)?""", RegexOption.IGNORE_CASE)
private val clockFormat = Regex("""(\d{1,4}):([0-5]\d)(?::([0-5]\d))?""")

// 列表中的纯数字按分钟解析。两段时码为分:秒，三段为时:分:秒。
internal fun catalogDurationMinutes(raw: String): Int? {
    val text = raw.trim().replace('：', ':')
    minuteFormat.matchEntire(text)?.let { return it.groupValues[1].toInt().takeIf { n -> n > 0 } }
    hourFormat.matchEntire(text)?.let {
        val minutes = it.groupValues[2].toIntOrNull() ?: 0
        return (it.groupValues[1].toInt() * 60 + minutes).takeIf { n -> n > 0 && minutes < 60 }
    }
    val (first, second, third) = clockFormat.matchEntire(text)?.destructured ?: return null
    val minutes = if (third.isEmpty()) first.toInt() else first.toInt() * 60 + second.toInt()
    return minutes.takeIf { it > 0 }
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
    val tags: List<String> = emptyList(),
    val isHd: Boolean = false,
    val is4k: Boolean = false,
    val hasMagnet: Boolean = false,
    val isLtx: Boolean = false,
    val playable: Boolean = false,
    val solo: Boolean = false,
    val hasTrailer: Boolean = false,
    val hasPictures: Boolean = false,
    val durationMinutes: Int? = null,
    val badgesOnly: Boolean = false,
) {
    /** 合并封面与预览图，供卡片切换与详情页画廊使用。 */
    val previewImages: List<String>
        get() = buildList {
            if (coverUrl.isNotBlank()) add(coverUrl)
            sampleUrls.forEach { url ->
                if (url.isNotBlank() && url !in this) add(url)
            }
        }

    val stillUrls: List<String>
        get() = sampleUrls.map { it.trim() }.filter { it != coverUrl.trim() && ExtCatalogService.isConfigured(it) }.distinct()

    /** 右侧只轮播剧照，没有剧照时单独显示封面。 */
    val sidePreviews: List<String>
        get() = stillUrls.ifEmpty {
            listOfNotNull(coverUrl.takeIf { it.isNotBlank() })
        }

    /** null means the detail gallery is still unknown. Don't flash a poster while waiting. */
    internal fun bannerUrls(detailStills: List<String>?, failed: Set<String>): List<String> {
        val available = (stillUrls + detailStills.orEmpty()).distinct().filterNot { it in failed || it == coverUrl }
        if (available.isNotEmpty()) return available
        if (detailStills == null && ExtCatalogService.isConfigured(detailUrl)) return emptyList()
        return listOfNotNull(coverUrl.takeIf { it.isNotBlank() && it !in failed })
    }

    /** 唯一存储键（足迹/收藏去重）。 */
    val storageKey: String
        get() = detailUrl.trim().ifBlank { code.ifBlank { id } }
}

data class ExtCatalogSectionLink(
    val label: String,
    val url: String,
)

data class ExtCatalogPage(
    val items: List<ExtCatalogItem>,
    val page: Int,
    val hasNext: Boolean,
    val pageUrl: String,
    val latestItems: List<ExtCatalogItem> = emptyList(),
    val filterLinks: Map<String, String> = emptyMap(),
    val sectionLinks: List<ExtCatalogSectionLink> = emptyList(),
    val sortLinks: Map<String, String> = emptyMap(),
    val collections: List<ExtCatalogCollection> = emptyList(),
    val topicLinks: List<ExtCatalogSectionLink> = emptyList(),
)

data class ExtCatalogMagnet(
    val title: String,
    val magnet: String,
    val sizeText: String = "",
    val dateText: String = "",
    val tags: List<String> = emptyList(),
    val isHd: Boolean = false,
    val hasSub: Boolean = false,
    val isLtx: Boolean = false,
)

data class ExtCatalogActor(
    val name: String,
    val avatarUrl: String = "",
    val profileUrl: String = "",
) {
    val storageKey: String
        get() = profileUrl.trim().ifBlank { name.trim() }

    val hasProfileUrl: Boolean
        get() {
            val clean = profileUrl.trim()
            return clean.startsWith("http://", true) || clean.startsWith("https://", true)
        }
}

data class ExtCatalogActorPage(
    val actor: ExtCatalogActor,
    val aliases: List<String> = emptyList(),
    val movieCount: Int = 0,
    val socialLabel: String = "",
    val socialUrl: String = "",
    val pageUrl: String = "",
    val page: Int = 1,
    val hasNext: Boolean = false,
    val nextPageUrl: String = "",
    val items: List<ExtCatalogItem> = emptyList(),
)

data class ExtCatalogActorGroup(
    val title: String,
    val actors: List<ExtCatalogActor>,
)

data class ExtCatalogActorsPage(
    val groups: List<ExtCatalogActorGroup> = emptyList(),
    val actors: List<ExtCatalogActor> = emptyList(),
    val page: Int = 1,
    val hasNext: Boolean = false,
    val pageUrl: String = "",
)

data class ExtCatalogCollection(
    val kindLabel: String,
    val name: String,
    val url: String = "",
) {
    val storageKey: String
        get() = "${kindLabel.trim()}|${url.trim().ifBlank { name.trim() }}"

    val hasUrl: Boolean
        get() {
            val clean = url.trim()
            return clean.startsWith("http://", true) || clean.startsWith("https://", true)
        }
}

data class ExtCatalogCollectionPage(
    val collection: ExtCatalogCollection,
    val pageUrl: String = "",
    val page: Int = 1,
    val hasNext: Boolean = false,
    val nextPageUrl: String = "",
    val items: List<ExtCatalogItem> = emptyList(),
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
    val metaLinks: Map<String, String> = emptyMap(),
    val tags: List<String> = emptyList(),
    val tagLinks: Map<String, String> = emptyMap(),
    val galleryUrls: List<String> = emptyList(),
    val description: String = "",
    val magnets: List<ExtCatalogMagnet> = emptyList(),
    val rating: Float = 0f,
    val ratingCount: Int = 0,
    val actors: List<ExtCatalogActor> = emptyList(),
    val actorItems: List<ExtCatalogItem> = emptyList(),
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
    // FC2（如 FC2-4621893 / FC2-PPV-4621893）与无码日期式番号（如 122526_001 / 012345-678）
    private val FC2_CODE_REGEX = Regex("\\b(FC2(?:-[A-Za-z]{1,6})?-\\d{4,8})\\b", RegexOption.IGNORE_CASE)
    private val UNCENSORED_CODE_REGEX = Regex("\\b(\\d{6}[-_]\\d{2,4})\\b")
    // 欧美站点式番号（如 Studio.2026.12.24 / Site.26.12.25），仅在插件解析模式启用
    private val WESTERN_CODE_REGEX = Regex("\\b([A-Za-z][A-Za-z0-9]{1,28}\\.(?:\\d{4}|\\d{2})\\.\\d{2}\\.\\d{2})\\b")
    private val DATE_REGEX = Regex("(\\d{4}[-/]\\d{2}[-/]\\d{2})")
    private val US_DATE_REGEX = Regex("\\b(\\d{1,2})/(\\d{1,2})/(\\d{4})\\b")
    private val RATING_REGEX = Regex("(?:^|[\\s：:])(\\d(?:\\.\\d{1,2})?)\\s*(?:分|/\\s*10)?(?:[\\s，,。；;]|$)")
    private val RATING_COUNT_REGEX = Regex("(\\d{1,7})\\s*(?:人|votes?|ratings?|评(?:价|论)?|評(?:價|論)?)(?!分)", RegexOption.IGNORE_CASE)
    private val SIZE_REGEX = Regex("(\\d+(?:\\.\\d+)?\\s*(?:TiB|GiB|MiB|KiB|TB|GB|MB|KB|B))", RegexOption.IGNORE_CASE)
    private val MAGNET_REGEX = Regex("magnet:\\?[^\"'\\s<>]+", RegexOption.IGNORE_CASE)
    private val SUB_REGEX = Regex("字幕|中字|含中字|中文字幕|繁中|简中|簡中|cnsub|\\b(?:chs|cht|chi)\\b|sub(?:title)?|(?:^|[-_\\s.\\[])u?c(?:$|[-_\\s.\\]]|\\.(?:mp4|mkv|avi|wmv|torrent))", RegexOption.IGNORE_CASE)
    private val HD_REGEX = Regex("\\b(?:hd|fhd|uhd|1080[pi]?|720[pi]?|2160[pi]?|4k|2k|bluray|blu-?ray|bd)\\b|高清|超清|高畫質|高画质|藍光|蓝光", RegexOption.IGNORE_CASE)
    private val UHD_4K_REGEX = Regex("\\b(?:4k|2160[pi]?|uhd)\\b|超高清", RegexOption.IGNORE_CASE)
    private val LTX_REGEX = Regex("\\bltx\\b|含ltx|ltx磁", RegexOption.IGNORE_CASE)
    private val MAGNET_BADGE_REGEX = Regex("磁力|磁鏈|磁链|可下載|可下载|下載|下载|有資源|有资源|magnet|download|\\bdl\\b", RegexOption.IGNORE_CASE)
    private val FILTER_LINK_NOISE_PATH = Regex("/(?:v|video|movie|movies|actors?|login|register|signup|signin|logout|account)(?:/|$)", RegexOption.IGNORE_CASE)
    private val SECTION_LINK_NOISE_PATH = Regex("/(?:(?:v|video|movie|movies)/[^/]+|actors?|login|register|signup|signin|logout|account|rankings?|search|lists?|users?|help|about|privacy|terms|app|download|feedback|faq)(?:/|$)", RegexOption.IGNORE_CASE)
    private val NON_SECTION_LABELS = setOf(
        "全部", "熱門", "热门", "最熱", "最热", "最新", "排行", "排行榜", "榜單", "榜单",
        "演員", "演员", "首頁", "首页", "主頁", "主页", "登入", "登录", "註冊", "注册",
        "搜尋", "搜索", "幫助", "帮助", "關於", "关于", "隱私", "隐私", "條款", "条款",
        "反饋", "反馈", "清單", "清单", "片單", "片单", "收藏", "足跡", "足迹", "下載", "下载",
        "可下載", "可下载", "含磁力", "磁力", "中字", "含中字", "字幕", "含字幕", "中文字幕",
        "高清", "hd", "fhd", "4k", "2160p", "單體", "单体", "單體作品", "单体作品",
        "更多", "下一頁", "下一页", "上一頁", "上一页", "next", "prev", "all", "hot", "new",
    )
    private val PROMO_SPAM_REGEX = Regex("(?:免費|免费|無廣告|无广告|線上觀看|在线观看|離線|离线).*[?？]|(?:無廣告|无广告).*(?:審查|审查)", RegexOption.IGNORE_CASE)
    private val ACTOR_LABEL_REGEX = Regex("^(?:演員|演员|主演|演職|演职|actors?(?:\\s*\\(s\\))?|cast)$", RegexOption.IGNORE_CASE)
    private val TAG_LABEL_REGEX = Regex("^(?:類別|类别|類型|类型|標籤|标签|分類|分类|genres?|tags?|category)$", RegexOption.IGNORE_CASE)
    private val AVATAR_LOCALE_LABEL_REGEX = Regex("導演|导演|片商|製作|制作|發行|发行|廠牌|厂牌|系列|director|maker|studio|publisher|label|series", RegexOption.IGNORE_CASE)
    private val JAPANESE_CHAR_REGEX = Regex("""[\u3040-\u30FF\u31F0-\u31FF]""")
    private val CSS_BG_URL_REGEX = Regex("""url\(\s*['"]?([^'")]+)['"]?\s*\)""", RegexOption.IGNORE_CASE)
    private val ACTOR_ID_REGEX = Regex("/actors/([^/?#]+)", RegexOption.IGNORE_CASE)
    private val ACTOR_MOVIE_COUNT_REGEX = Regex("(\\d{1,6})\\s*(?:部影片|部作品|部电影|部電影|影片|作品|movies?|videos?|works?)", RegexOption.IGNORE_CASE)
    private val ACTOR_ALIAS_NOISE_REGEX = Regex("部影片|部作品|部电影|部電影|\\d+\\s*(?:movies?|videos?|works?)|^\\d+$", RegexOption.IGNORE_CASE)
    private val CHROME_TAGS = setOf("nav", "header", "footer", "aside")
    private val CHROME_CLASSES = setOf("navbar", "navbar-menu", "navbar-dropdown", "navbar-brand", "menu", "tabs", "breadcrumb", "dropdown", "modal", "announcement", "banner", "ad", "sidebar", "footer", "header")
    private val NON_ACTOR_LABELS = setOf(
        "有碼", "有码", "無碼", "无码", "歐美", "欧美", "fc2", "動漫", "动漫",
        "全部", "熱門", "热门", "最新", "排行", "排行榜", "榜單", "榜单", "字幕", "高清",
        "免費", "免费", "線上", "线上", "登入", "登录", "註冊", "注册", "中字",
        "無修正", "无修正", "步兵", "騎兵", "骑兵", "類別", "类别", "更多", "首頁", "首页",
        "演員", "演员", "分類", "分类", "標籤", "标签",
    )
    private val NON_ACTOR_PATH_SEGMENTS = setOf(
        "", "censored", "uncensored", "western", "fc2", "anime",
        "list", "top", "hot", "rankings", "new", "all", "tags", "genre", "categories",
    )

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
        require(isConfigured(cleanBase)) { "请先在「站源设置」中填写 AVDB 站点地址" }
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
        val plugin = ExtSourcePluginEngine.activeOrNull()
        return buildMap {
            if (referer.startsWith("http://", true) || referer.startsWith("https://", true)) {
                put("Referer", referer)
            }
            put("User-Agent", creds.userAgent.ifBlank { BROWSER_UA })
            var cookie = plugin?.headers?.entries
                ?.firstOrNull { it.key.equals("Cookie", true) }?.value.orEmpty()
            if (plugin != null && plugin.mode == ExtPluginMode.HTML) {
                val sessionCookie = ExtSessionCookieStore.cookieHeaderFor(targetUrl.ifBlank { plugin.baseUrl })
                if (sessionCookie.isNotEmpty()) {
                    cookie = ExtSourcePluginEngine.mergeCookies(cookie, sessionCookie)
                }
            }
            if (creds.cookie.isNotBlank()) {
                cookie = ExtSourcePluginEngine.mergeCookies(cookie, creds.cookie)
            }
            if (cookie.isNotBlank()) put("Cookie", cookie)
            if (plugin != null) {
                plugin.headers.forEach { (k, v) ->
                    if (!k.equals("Accept", true) && !k.equals("Host", true) &&
                        !k.equals("Content-Length", true) && !k.equals("Cookie", true)
                    ) {
                        put(k, v)
                    }
                }
            }
            if (ResourceSourcePrefs.isExtImageXorDecodeEnabled() || plugin?.image?.xorDecode == true) {
                put(ExtImageDecoder.HEADER_XOR_DECODE, "1")
            }
        }
    }

    /** 将竖版缩略图路径转换为横版封面路径（仅针对标准缩略图目录命名，其它地址原样返回）。 */
    internal fun wideCoverOf(rawUrl: String): String {
        val clean = rawUrl.trim()
        if (clean.isBlank()) return ""
        return clean
            .replace("/small_thumbs/", "/covers/")
            .replace("/small_covers/", "/covers/")
            .replace("/thumbs/", "/covers/")
    }

    /** 将横版封面路径转换为干净的正面竖封路径（仅针对 /covers/ 与 /thumbs/ 目录命名）。 */
    internal fun portraitCoverOf(rawUrl: String): String {
        val clean = rawUrl.trim()
        if (clean.isBlank()) return ""
        return clean
            .replace("/thumbs/", "/small_covers/")
            .replace("/small_thumbs/", "/small_covers/")
            .replace("/covers/", "/small_covers/")
    }

    /** 日期归一为 YYYY-MM-DD；兼容 MM/DD/YYYY（英文页面 .meta）与 YYYY/MM/DD。 */
    private fun normalizeDateText(raw: String): String {
        if (raw.isBlank()) return ""
        DATE_REGEX.find(raw)?.groupValues?.getOrNull(1)?.let { return it }
        US_DATE_REGEX.find(raw)?.let { m ->
            val mo = m.groupValues[1].padStart(2, '0')
            val d = m.groupValues[2].padStart(2, '0')
            val y = m.groupValues[3]
            return "$y-$mo-$d"
        }
        return ""
    }

    /** 清洗标题：去除开头番号、站方标签（【FANZA限定】等）、末尾蓝光/BOD 标注与写真附赠后缀。 */
    /** 清洗标题：保留番号前缀（与卡片编号行一致），清理站方宣传标签与末尾蓝光/写真附赠后缀。 */
    internal fun cleanDisplayTitle(raw: String, code: String): String {
        var t = raw.replace(Regex("\\s+"), " ").trim()
        t = t.replace("显示原标题", "").replace("顯示原標題", "").trim()
        // 去掉番号前缀再清理站方宣传词，最后把番号拼回最前面，避免【FANZA限定】卡在番号后残留
        val prefixCode = Regex("^\\s*" + Regex.escape(code) + "\\s*[:：\\-－—]?\\s*", RegexOption.IGNORE_CASE)
        val codeMatch = if (code.isNotBlank()) prefixCode.find(t)?.value else null
        if (codeMatch != null) t = t.removePrefix(codeMatch).trim()
        t = t.replace(Regex("【(?:配信専用|FANZA限定|先行配信|数量限定|BOD専用)】"), "").trim()
        t = t.replace(Regex("[(（]ブルーレイディスク(?:\\+DVD)?[)）]"), "").trim()
        t = t.replace(Regex("[(（][Bb][Oo][Dd][)）]"), "").trim()
        t = t.replace(Regex("[\\s\\u3000]+[^\\s\\u3000]{0,28}写真[^\\s\\u3000]{0,25}$"), "").trim()
        t = t.replace(Regex("[\\s\\u3000]+(?:チェキ付き|パンティと写真付き|パンティ付き)$"), "").trim()
        if (codeMatch != null && t.isNotBlank() && !t.startsWith(code, ignoreCase = true)) {
            t = "${code.trim()} $t"
        }
        return t.ifBlank { raw.trim() }
    }

    /** 解析 5 分制（「4.35分, 由799人評價」或英文「4.27, by 1023 users」）或 10 分制评分，统一归一为 10 分制。 */
    private fun parseNormalizedRating(scoreText: String, fallback: Float): Pair<Float, Int> {
        val mZh = Regex("(\\d(?:\\.\\d{1,2})?)\\s*分").find(scoreText)
        if (mZh != null) {
            val rawScore = mZh.groupValues[1].toFloatOrNull() ?: 0f
            val count = Regex("(\\d{1,7})\\s*(?:人|名)").find(scoreText)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val normalized = if (rawScore <= 5.05f) rawScore * 2f else rawScore
            return (normalized.coerceIn(0f, 10f)) to count
        }
        val mEn = Regex("(?<![\\d.])(\\d(?:\\.\\d{1,2})?)\\s*(?:,\\s*by\\s+(\\d{1,7})\\s*(?:users?|ratings?|votes?))", RegexOption.IGNORE_CASE).find(scoreText)
        if (mEn != null) {
            val rawScore = mEn.groupValues[1].toFloatOrNull() ?: 0f
            val count = mEn.groupValues[2].toIntOrNull() ?: 0
            val normalized = if (rawScore <= 5.05f) rawScore * 2f else rawScore
            return (normalized.coerceIn(0f, 10f)) to count
        }
        val mEnBare = Regex("(?<![\\d.])([1-5](?:\\.\\d{1,2})?)(?![\\d.])\\s*by\\s+(\\d{1,7})", RegexOption.IGNORE_CASE).find(scoreText)
        if (mEnBare != null) {
            val rawScore = mEnBare.groupValues[1].toFloatOrNull() ?: 0f
            val count = mEnBare.groupValues[2].toIntOrNull() ?: 0
            val normalized = if (rawScore <= 5.05f) rawScore * 2f else rawScore
            return (normalized.coerceIn(0f, 10f)) to count
        }
        return fallback to 0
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
        filterKey: String = "",
        sortKey: String = "",
        filterYear: String = "",
        filterMonth: String = "",
        filterTags: String = "",
        filterDuration: String = "",
    ): ExtCatalogPage = withContext(Dispatchers.IO) {
        val plugin = ExtSourcePluginEngine.activeOrNull()
        if (plugin != null) {
            return@withContext ExtSourcePluginEngine.fetchList(
                plugin = plugin,
                tab = tab,
                sort = sort,
                period = period,
                query = query,
                page = page,
                sectionValue = category,
                filterKey = filterKey,
                sortKey = sortKey,
                filterYear = filterYear,
                filterMonth = filterMonth,
                filterTags = filterTags,
                filterDuration = filterDuration,
                client = client,
            )
        }
        val url = buildListUrl(baseUrl, tab, sort, period, query, page, category)
        val html = fetchHtml(siteName, url, baseUrl, client)
        parseListHtml(html, url, page.coerceAtLeast(1))
    }

    suspend fun fetchListByUrl(
        url: String,
        siteName: String,
        referer: String,
        page: Int = 1,
        client: OkHttpClient = AppGraph.http,
    ): ExtCatalogPage = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(1)
        val plugin = ExtSourcePluginEngine.activeOrNull()
        if (plugin != null) {
            if (ExtSourcePluginEngine.isPluginSectionUrl(url)) {
                return@withContext ExtSourcePluginEngine.fetchList(
                    plugin = plugin,
                    tab = ExtCatalogTab.DISCOVER,
                    sort = ExtCatalogSort.DEFAULT,
                    period = ExtCatalogPeriod.WEEK,
                    query = "",
                    page = safePage,
                    sectionValue = ExtSourcePluginEngine.extractSectionValue(url),
                    client = client,
                )
            }
            if (isConfigured(url) && plugin.allBaseUrls.any { b ->
                    runCatching { URI(url).host.equals(URI(b).host, ignoreCase = true) }.getOrDefault(false)
                }
            ) {
                val target = withPageParam(url, safePage)
                val html = fetchHtml(siteName, target, plugin.baseUrl, client)
                return@withContext parseListHtml(html, target, safePage)
            }
        }
        val target = withPageParam(url, safePage)
        require(isConfigured(target)) { "筛选链接无效" }
        val html = fetchHtml(siteName, target, referer, client)
        parseListHtml(html, target, safePage)
    }

    internal fun withPageParam(url: String, page: Int): String {
        val clean = url.trim()
        if (clean.isEmpty()) return ""
        if (page <= 1) return clean
        return if (Regex("([?&])page=\\d+").containsMatchIn(clean)) {
            Regex("([?&])page=\\d+").replace(clean, "$1page=$page")
        } else {
            val hashIdx = clean.indexOf('#')
            val beforeHash = if (hashIdx >= 0) clean.substring(0, hashIdx) else clean
            val hash = if (hashIdx >= 0) clean.substring(hashIdx) else ""
            val sep = if (beforeHash.contains('?')) "&" else "?"
            "$beforeHash${sep}page=$page$hash"
        }
    }

    internal fun matchesItemFilter(item: ExtCatalogItem, filter: String): Boolean {
        val cleanFilter = filter.trim()
        if (cleanFilter.isEmpty() || cleanFilter == "全部") return true
        val combined = buildString {
            append(item.badge).append(' ')
            append(item.title).append(' ')
            append(item.category).append(' ')
            item.tags.forEach { append(it).append(' ') }
        }
        return when (cleanFilter) {
            "高清" -> item.isHd || item.is4k || HD_REGEX.containsMatchIn(combined)
            "中字", "含字幕" -> item.hasSub || SUB_REGEX.containsMatchIn(combined) || item.badge.contains("字")
            "可下载" -> item.hasMagnet || item.hasSub || item.isHd || item.is4k || item.isLtx || MAGNET_BADGE_REGEX.containsMatchIn(combined)
            "4K" -> item.is4k || UHD_4K_REGEX.containsMatchIn(combined)
            "LTX", "ltx" -> item.isLtx || LTX_REGEX.containsMatchIn(combined)
            "热门" -> true
            else -> item.category.equals(cleanFilter, true) ||
                item.badge.equals(cleanFilter, true) ||
                item.tags.any { it.equals(cleanFilter, true) }
        }
    }

    internal fun filterLatestItems(
        latestItems: List<ExtCatalogItem>,
        allItems: List<ExtCatalogItem>,
        filter: String,
    ): List<ExtCatalogItem> {
        val cleanFilter = filter.trim()
        if (cleanFilter.isEmpty() || cleanFilter == "全部") {
            return latestItems.ifEmpty { allItems.take(8) }
        }
        if (cleanFilter == "热门") {
            val pool = latestItems.ifEmpty { allItems }
            return pool.sortedByDescending { it.rating * 100f + it.ratingCount.coerceAtMost(999) / 10f }
        }
        val pool = (latestItems + allItems).distinctBy { it.storageKey }
        return pool.filter { matchesItemFilter(it, cleanFilter) }
    }

    // Only keep gallery URLs. Scrolling past a card must never record a detail view.
    private data class StillsEntry(val urls: List<String>, val expiresAt: Long)
    private val stillsCache = LinkedHashMap<String, StillsEntry>(64, 0.75f, true)
    private val stillsSlots = Semaphore(2)
    private val stillsLocks = Array(16) { Mutex() }

    internal fun cachedStills(item: ExtCatalogItem): List<String>? = synchronized(stillsCache) {
        stillsCache[item.detailUrl]?.takeIf { it.expiresAt > System.currentTimeMillis() }?.urls
    }

    private fun cacheStills(url: String, urls: List<String>) = synchronized(stillsCache) {
        val ttl = if (urls.isEmpty()) 60_000L else 15 * 60_000L
        stillsCache[url] = StillsEntry(urls, System.currentTimeMillis() + ttl)
        if (stillsCache.size > 128) stillsCache.remove(stillsCache.keys.first())
    }

    internal suspend fun fetchStills(
        item: ExtCatalogItem,
        client: OkHttpClient = AppGraph.http,
    ): List<String> {
        val url = item.detailUrl
        if (!isConfigured(url)) return emptyList()
        cachedStills(item)?.let { return it }
        val lock = stillsLocks[url.hashCode().mod(stillsLocks.size)]
        return lock.withLock {
            cachedStills(item) ?: stillsSlots.withPermit {
                withContext(Dispatchers.IO) {
                    val plugin = ExtSourcePluginEngine.activeOrNull()
                    val stills = if (plugin != null) {
                        ExtSourcePluginEngine.fetchStills(plugin, item, client)
                    } else {
                        val html = fetchHtml("AVDB", url, item.referer, client)
                        extractGallery(Jsoup.parse(html, url), url, item.coverUrl).second
                    }
                    ensureActive()
                    cacheStills(url, stills)
                    stills
                }
            }
        }
    }

    // 筛选和海报轮播共享并发上限；已查过详情的影片无需为剧照再请求一次。
    internal suspend fun fetchFilterDetail(plugin: ExtSourcePlugin, item: ExtCatalogItem): ExtCatalogDetail =
        stillsSlots.withPermit {
            val detail = ExtSourcePluginEngine.fetchCardDetail(plugin, item)
            if (item.detailUrl.isNotBlank()) cacheStills(item.detailUrl, detail.item.stillUrls)
            detail
        }

    suspend fun fetchDetail(
        item: ExtCatalogItem,
        baseUrl: String,
        siteName: String,
        client: OkHttpClient = AppGraph.http,
    ): ExtCatalogDetail = withContext(Dispatchers.IO) {
        val plugin = ExtSourcePluginEngine.activeOrNull()
        if (plugin != null) {
            return@withContext ExtSourcePluginEngine.fetchDetail(plugin, item, client)
                .also { if (item.detailUrl.isNotBlank()) cacheStills(item.detailUrl, it.item.stillUrls) }
        }
        val target = item.detailUrl.trim()
        require(isConfigured(target)) { "该条目缺少有效的详情页地址" }
        val html = fetchHtml(siteName, target, baseUrl, client)
        parseDetailHtml(html, item, target).also { cacheStills(target, it.item.stillUrls) }
    }

    /** 构造演员主页分页请求地址：优先直连 actor.profileUrl，缺少主页地址时回退到按姓名搜索。 */
    fun buildActorUrl(
        actor: ExtCatalogActor,
        baseUrl: String,
        page: Int = 1,
        pageUrlOverride: String = "",
    ): String {
        val safePage = page.coerceAtLeast(1)
        val overrideUrl = pageUrlOverride.trim()
        if (overrideUrl.startsWith("http://", true) || overrideUrl.startsWith("https://", true)) {
            return overrideUrl
        }
        if (actor.hasProfileUrl) {
            return appendOrReplacePageParam(actor.profileUrl.trim(), safePage)
        }
        return buildListUrl(
            baseUrl = baseUrl,
            tab = ExtCatalogTab.SEARCH,
            sort = ExtCatalogSort.DEFAULT,
            period = ExtCatalogPeriod.WEEK,
            query = actor.name.trim(),
            page = safePage,
        )
    }

    private fun appendOrReplacePageParam(rawUrl: String, page: Int): String {
        if (page <= 1) return rawUrl
        val hashIndex = rawUrl.indexOf('#')
        val fragment = if (hashIndex >= 0) rawUrl.substring(hashIndex) else ""
        val withoutFragment = if (hashIndex >= 0) rawUrl.substring(0, hashIndex) else rawUrl
        val qIndex = withoutFragment.indexOf('?')
        if (qIndex < 0) return "$withoutFragment?page=$page$fragment"
        val base = withoutFragment.substring(0, qIndex)
        val query = withoutFragment.substring(qIndex + 1)
        val parts = query.split('&').filter { it.isNotBlank() && !it.startsWith("page=", true) }
        val nextQuery = (parts + "page=$page").joinToString("&")
        return "$base?$nextQuery$fragment"
    }

    suspend fun fetchActorPage(
        actor: ExtCatalogActor,
        baseUrl: String,
        siteName: String,
        page: Int = 1,
        pageUrlOverride: String = "",
        client: OkHttpClient = AppGraph.http,
    ): ExtCatalogActorPage = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(1)
        val plugin = ExtSourcePluginEngine.activeOrNull()
        if (plugin != null) {
            return@withContext ExtSourcePluginEngine.fetchActorPage(plugin, actor, safePage, client)
        }
        val target = buildActorUrl(actor, baseUrl, safePage, pageUrlOverride)
        val html = fetchHtml(siteName, target, baseUrl, client)
        parseActorPageHtml(html, actor, target, safePage)
    }

    /** 构造制作商/导演/系列/发行/类别列表页请求地址，优先直连实体 href，缺失时回退姓名搜索。 */
    fun buildCollectionUrl(
        collection: ExtCatalogCollection,
        baseUrl: String,
        page: Int = 1,
        pageUrlOverride: String = "",
    ): String {
        val safePage = page.coerceAtLeast(1)
        val overrideUrl = pageUrlOverride.trim()
        if (overrideUrl.startsWith("http://", true) || overrideUrl.startsWith("https://", true)) {
            return overrideUrl
        }
        if (collection.hasUrl) {
            return appendOrReplacePageParam(collection.url.trim(), safePage)
        }
        return buildListUrl(
            baseUrl = baseUrl,
            tab = ExtCatalogTab.SEARCH,
            sort = ExtCatalogSort.DEFAULT,
            period = ExtCatalogPeriod.WEEK,
            query = collection.name.trim(),
            page = safePage,
        )
    }

    suspend fun fetchCollectionPage(
        collection: ExtCatalogCollection,
        baseUrl: String,
        siteName: String,
        page: Int = 1,
        pageUrlOverride: String = "",
        client: OkHttpClient = AppGraph.http,
    ): ExtCatalogCollectionPage = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(1)
        val plugin = ExtSourcePluginEngine.activeOrNull()
        if (plugin != null) {
            return@withContext ExtSourcePluginEngine.fetchCollectionPage(plugin, collection, safePage, client)
        }
        val target = buildCollectionUrl(collection, baseUrl, safePage, pageUrlOverride)
        val html = fetchHtml(siteName, target, baseUrl, client)
        parseCollectionPageHtml(html, collection, target, safePage)
    }

    /** 搜索演员：HTML 模式尝试解析演员卡，JSON 插件模式从搜索结果条目关联的详情/演员名称中提取匹配项。 */
    suspend fun searchActors(
        baseUrl: String,
        siteName: String,
        query: String,
        client: OkHttpClient = AppGraph.http,
    ): List<ExtCatalogActor> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        val plugin = ExtSourcePluginEngine.activeOrNull()
        if (plugin != null) {
            return@withContext ExtSourcePluginEngine.searchActors(plugin, clean, 1, client)
        }
        val url = buildListUrl(baseUrl, ExtCatalogTab.SEARCH, ExtCatalogSort.DEFAULT, ExtCatalogPeriod.WEEK, clean, 1)
        val html = fetchHtml(siteName, url, baseUrl, client)
        extractSearchActorsFromHtml(html, url)
    }

    internal fun extractSearchActorsFromHtml(html: String, pageUrl: String): List<ExtCatalogActor> {
        val doc = Jsoup.parse(html, pageUrl)
        val seen = HashSet<String>()
        val out = mutableListOf<ExtCatalogActor>()
        doc.select(".actor-box").filter { !it.isChromeOrNav() }.forEach { box ->
            val anchor = box.selectFirst("a[href*='/actors/']") ?: return@forEach
            val href = resolveUrl(anchor.attr("href").trim(), pageUrl)
            if (!isConfigured(href) || !ACTOR_ID_REGEX.containsMatchIn(href)) return@forEach
            val strongText = box.selectFirst("strong")?.text()?.trim().orEmpty()
            val name = strongText.ifBlank { anchor.attr("title").substringBefore(',').trim() }
                .ifBlank { anchor.text().trim() }
                .replace(Regex("\\s+"), " ")
                .take(32)
            if (name.isEmpty() || name.lowercase(Locale.ROOT) in NON_ACTOR_LABELS) return@forEach
            val avatar = box.selectFirst("img")?.let { extractImageUrl(it, pageUrl) }.orEmpty()
                .ifBlank { extractAvatarFromElement(anchor, pageUrl) }
            if (seen.add(href)) {
                out += ExtCatalogActor(name = name, avatarUrl = avatar, profileUrl = href)
            }
        }
        if (out.isEmpty()) {
            // 非标准演员卡结构兜底
            doc.select(".actors .box, .actor-list .item").filter { !it.isChromeOrNav() }.forEach { el ->
                val anchor = el.selectFirst("a[href*='/actors/']") ?: return@forEach
                val href = resolveUrl(anchor.attr("href").trim(), pageUrl)
                if (!isConfigured(href) || !ACTOR_ID_REGEX.containsMatchIn(href)) return@forEach
                val name = el.selectFirst("strong, .name, .actor-name, .title")?.text()?.trim()
                    ?.ifBlank { anchor.text().trim() }.orEmpty()
                    .replace(Regex("\\s+"), " ")
                    .take(32)
                if (name.isEmpty() || name.lowercase(Locale.ROOT) in NON_ACTOR_LABELS) return@forEach
                val avatar = el.selectFirst("img")?.let { extractImageUrl(it, pageUrl) }.orEmpty()
                if (seen.add(href)) {
                    out += ExtCatalogActor(name = name, avatarUrl = avatar, profileUrl = href)
                }
            }
        }
        return out.take(24)
    }

    internal fun parseCollectionPageHtml(
        html: String,
        collection: ExtCatalogCollection,
        pageUrl: String,
        page: Int = 1,
        forPlugin: Boolean = false,
    ): ExtCatalogCollectionPage {
        val doc = Jsoup.parse(html, pageUrl)
        val listPage = parseListHtml(html, pageUrl, page, forPlugin = forPlugin)
        val nextUrl = findNextPageUrl(doc, pageUrl, page)
        return ExtCatalogCollectionPage(
            collection = collection,
            pageUrl = pageUrl,
            page = page,
            hasNext = listPage.hasNext || nextUrl.isNotBlank(),
            nextPageUrl = nextUrl,
            items = listPage.items,
        )
    }

    internal fun parseActorPageHtml(
        html: String,
        actor: ExtCatalogActor,
        pageUrl: String,
        page: Int = 1,
        forPlugin: Boolean = false,
    ): ExtCatalogActorPage {
        val doc = Jsoup.parse(html, pageUrl)
        val listPage = parseListHtml(html, pageUrl, page, forPlugin = forPlugin)
        val nextUrl = findNextPageUrl(doc, pageUrl, page)

        // 优先从演员资料头部提取（避免扫描到下方作品卡片）
        val headerContainers = doc.select(
            ".actor-section, .actor-info, .profile-header, .actor-header, .hero, .section-meta",
        ).filterNot { it.isChromeOrNav() }
        val headerRoot = headerContainers.firstOrNull()

        val parsedAvatar = doc.select(".actor-avatar .avatar, .actor-avatar img, span.avatar[style*=background], .section-columns .avatar").let { list ->
            list.firstNotNullOfOrNull { el -> extractAvatarFromElement(el, pageUrl).takeIf { it.isNotBlank() } }.orEmpty()
        }.ifBlank {
            headerContainers.firstNotNullOfOrNull { el ->
                extractAvatarFromElement(el, pageUrl).takeIf { it.isNotBlank() }
            }.orEmpty()
        }
        val resolvedAvatar = parsedAvatar.ifBlank { actor.avatarUrl }.ifBlank {
            val coverSeed = listPage.items.firstOrNull()?.coverUrl.orEmpty()
            val preferJpg = actor.avatarUrl.contains(".jpg", true) ||
                (actor.name + pageDataTitleHint(doc)).let { JAPANESE_CHAR_REGEX.containsMatchIn(it) || coverSeed.isNotBlank() }
            if (coverSeed.isNotBlank()) deriveAvatarUrl(coverSeed, actor.profileUrl, preferJpg) else ""
        }

        val rawName = doc.selectFirst(
            ".actor-section-name, .actor-name, .profile-name, h1.title, h2.title, h1",
        )?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            .let { text -> text.substringBefore(',').substringBefore('，').trim() }
        val displayName = actor.name.ifBlank { rawName.ifBlank { "未知演员" } }

        val headerMetaText = buildString {
            headerContainers.forEach { el ->
                val text = el.text().trim()
                if (text.length in 1..400) {
                    append(text)
                    append('\n')
                }
            }
            if (isEmpty()) {
                doc.select(".section-meta, .actor-meta, .subtitle").take(3).forEach { el ->
                    append(el.text().trim())
                    append('\n')
                }
            }
        }

        val movieCount = ACTOR_MOVIE_COUNT_REGEX.find(headerMetaText)
            ?.groupValues?.getOrNull(1)?.toIntOrNull()?.coerceAtLeast(0) ?: 0

        val aliases = LinkedHashSet<String>()
        val nameLower = displayName.lowercase(Locale.ROOT)
        doc.select(".actor-section-name, .actor-aliases, .section-meta, .actor-meta")
            .filterNot { it.isChromeOrNav() }
            .forEach { el ->
                val text = el.text().trim()
                if (text.length > 260) return@forEach
                text.split(',', '，', '/', '、', '\n', '·')
                    .map { it.trim().trim('"', '“', '”', '(', ')', '（', '）') }
                    .filter { part ->
                        part.length in 1..30 &&
                            part.lowercase(Locale.ROOT) != nameLower &&
                            !ACTOR_ALIAS_NOISE_REGEX.containsMatchIn(part) &&
                            part.lowercase(Locale.ROOT) !in NON_ACTOR_LABELS &&
                            !part.equals("twitter", true) &&
                            !part.equals("instagram", true) &&
                            !part.equals("telegram", true) &&
                            !part.startsWith("http", true)
                    }
                    .forEach { aliases += it }
            }

        // 解析主流社交主页链接（跳过分享意图链接）
        var socialLabel = ""
        var socialUrl = ""
        val socialScope = headerContainers.ifEmpty { listOfNotNull(doc.selectFirst("main, .container, body")) }
        outer@ for (container in socialScope) {
            for (a in container.select("a[href]")) {
                if (a.parents().any { p -> p.hasClass("movie-list") || p.hasClass("video-list") }) continue
                val href = a.absUrl("href").ifBlank { a.attr("href") }.trim()
                val label = detectSocialLabel(href)
                if (label.isNotEmpty()) {
                    socialLabel = label
                    socialUrl = href
                    break@outer
                }
            }
        }
        // 避免误把作品列表当成 headerRoot 之后漏抓，再兜底扫描顶层非列表区社交链接
        if (socialUrl.isEmpty() && headerRoot != null) {
            for (a in doc.select("a[href]")) {
                if (a.isChromeOrNav()) continue
                if (a.parents().any { p -> p.hasClass("movie-list") || p.hasClass("video-list") || p.hasClass("item") }) continue
                val href = a.absUrl("href").ifBlank { a.attr("href") }.trim()
                val label = detectSocialLabel(href)
                if (label.isNotEmpty()) {
                    socialLabel = label
                    socialUrl = href
                    break
                }
            }
        }

        return ExtCatalogActorPage(
            actor = actor.copy(name = displayName, avatarUrl = resolvedAvatar),
            aliases = aliases.take(12),
            movieCount = movieCount,
            socialLabel = socialLabel,
            socialUrl = socialUrl,
            pageUrl = pageUrl,
            page = page,
            hasNext = listPage.hasNext || nextUrl.isNotBlank(),
            nextPageUrl = nextUrl,
            items = listPage.items,
        )
    }

    private fun detectSocialLabel(rawUrl: String): String {
        val uri = runCatching { URI(rawUrl) }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return ""
        if (scheme != "http" && scheme != "https") return ""
        val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return ""
        val path = uri.path?.lowercase(Locale.ROOT).orEmpty()
        if (path.contains("/intent/") || path.contains("/share") || path == "/" || path.isBlank()) return ""
        return when {
            host == "twitter.com" || host == "mobile.twitter.com" -> "Twitter"
            host == "x.com" -> "X"
            host == "instagram.com" -> "Instagram"
            host == "t.me" -> "Telegram"
            else -> ""
        }
    }

    private fun findNextPageUrl(doc: org.jsoup.nodes.Document, pageUrl: String, page: Int): String {
        val nextEl = doc.select("a.pagination-next, a[rel=next], a[href]").firstOrNull { a ->
            val cls = a.className()
            val rel = a.attr("rel")
            val text = a.text().trim()
            val href = a.attr("href").trim()
            href.isNotEmpty() && !href.startsWith("#") && !href.startsWith("javascript:", true) && (
                cls.contains("pagination-next", true) ||
                    rel.equals("next", true) ||
                    text.equals("下一页") ||
                    text.equals("下一頁") ||
                    text.equals("Next", true) ||
                    Regex("[?&]page=${page + 1}(?:&|$)").containsMatchIn(href)
                )
        } ?: return ""
        val raw = nextEl.absUrl("href").ifBlank { nextEl.attr("href").trim() }
        return resolveUrl(raw, pageUrl)
    }

    internal fun parseListHtml(
        html: String,
        pageUrl: String,
        page: Int,
        forPlugin: Boolean = false,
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
                val item = extractCardItem(card, pageUrl, forceLatest = true, forPlugin = forPlugin) ?: return@forEach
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
            val item = extractCardItem(card, pageUrl, forPlugin = forPlugin) ?: continue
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
                    isHd = HD_REGEX.containsMatchIn(title),
                    is4k = UHD_4K_REGEX.containsMatchIn(title),
                ).withFilterFlags(anchor)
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
                text.equals("下一頁") ||
                text.equals("Next", true) ||
                Regex("[?&]page=${page + 1}(?:&|$)").containsMatchIn(href)
        }
        return ExtCatalogPage(
            items = items,
            page = page,
            hasNext = hasNext,
            pageUrl = pageUrl,
            latestItems = latestItems,
            filterLinks = extractFilterLinks(doc, pageUrl),
            sectionLinks = extractSectionLinks(doc, pageUrl),
            sortLinks = extractSortLinks(doc, pageUrl),
            topicLinks = if (forPlugin) extractTopicLinks(doc, pageUrl) else emptyList(),
        )
    }

    // 标签目录和组合链接只取站点实际给出的同源地址，保留同名但条件不同的链接。
    private fun extractTopicLinks(doc: org.jsoup.nodes.Document, pageUrl: String): List<ExtCatalogSectionLink> {
        val origin = originOf(pageUrl).ifBlank { return emptyList() }
        return doc.select("a[href]").mapNotNull { a ->
            val url = a.absUrl("href").substringBefore('#')
            if (!url.startsWith("$origin/")) return@mapNotNull null
            val path = url.removePrefix(origin).substringBefore('?').trim('/')
            if (path.substringBefore('/') !in setOf("tags", "genres", "genre")) return@mapNotNull null
            val label = a.attr("data-tag-name").ifBlank { a.text() }.trim()
            if (label.length !in 1..48 || a.attr("rel") in setOf("prev", "next")) return@mapNotNull null
            ExtCatalogSectionLink(label, url)
        }.distinct()
    }

    private fun normalizeFilterLabel(raw: String): String? {
        val clean = raw.replace(Regex("\\s+"), "").lowercase(Locale.ROOT)
        return when (clean) {
            "中字", "含中字", "字幕", "含字幕", "中文字幕", "繁中", "简中", "簡中", "sub", "chs", "cht" -> "中字"
            "可下载", "可下載", "含磁链", "含磁鏈", "含磁力", "磁力", "有资源", "有資源", "download", "downloadable", "magnet" -> "可下载"
            "高清", "hd", "fhd", "1080p", "高畫質", "高画质", "藍光", "蓝光", "超清" -> "高清"
            "4k", "2160p", "uhd", "超高清", "4k超清" -> "4K"
            "熱門", "热门", "最熱", "最热", "hot" -> "热门"
            else -> null
        }
    }

    private fun normalizeSortLabel(raw: String): String? {
        val clean = raw.replace(Regex("\\s+"), "").lowercase(Locale.ROOT)
        return when (clean) {
            "最新发布", "最新發布", "发布日期", "發布日期", "按发布日期", "最新" -> "最新发布"
            "磁力更新", "最新磁力", "含磁力", "按磁力更新", "磁力" -> "磁力更新"
            "评分优先", "評分優先", "评分最高", "評分最高", "评分", "評分", "熱門", "热门", "热度", "熱度" -> "评分优先"
            else -> null
        }
    }

    private fun extractSectionLinks(doc: org.jsoup.nodes.Document, pageUrl: String): List<ExtCatalogSectionLink> {
        val origin = originOf(pageUrl)
        if (origin.isEmpty()) return emptyList()
        val results = mutableListOf<ExtCatalogSectionLink>()
        val seenLabels = HashSet<String>()
        val seenUrls = HashSet<String>()
        val groups = listOf(
            ".navbar-start a[href], .sub-menu a[href], .category-tabs a[href], .category-bar a[href], .categories a[href], .latest-section .tabs a[href]",
            "nav a[href], .tabs a[href]",
        )
        for (selector in groups) {
            for (a in doc.select(selector)) {
                if (results.size >= 10) return results
                val rawText = a.text().replace(Regex("\\s+"), " ").trim()
                if (rawText.isEmpty() || rawText.length > 8) continue
                val keyLower = rawText.replace(" ", "").lowercase(Locale.ROOT)
                if (keyLower in NON_SECTION_LABELS) continue
                if (normalizeFilterLabel(rawText) != null) continue
                val rawHref = a.attr("href").trim()
                if (rawHref.isEmpty() || rawHref.startsWith("#") || rawHref.startsWith("javascript:", true)) continue
                val resolved = resolveUrl(a.absUrl("href").ifBlank { rawHref }, pageUrl)
                if (!isConfigured(resolved) || originOf(resolved) != origin) continue
                val uri = runCatching { URI(resolved) }.getOrNull() ?: continue
                val path = uri.path.orEmpty()
                if (path.isEmpty() || path == "/" && uri.query.isNullOrBlank()) continue
                if (SECTION_LINK_NOISE_PATH.containsMatchIn(path)) continue
                if (uri.query.orEmpty().contains("q=")) continue
                if (seenLabels.add(keyLower) && seenUrls.add(resolved)) {
                    results += ExtCatalogSectionLink(label = rawText, url = resolved)
                }
            }
        }
        return results
    }

    private fun extractSortLinks(doc: org.jsoup.nodes.Document, pageUrl: String): Map<String, String> {
        val origin = originOf(pageUrl)
        if (origin.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (a in doc.select(".sort-bar a[href], .filters a[href], .dropdown-menu a[href], .tabs a[href]")) {
            val rawText = a.text().trim()
            if (rawText.isEmpty() || rawText.length > 8) continue
            val key = normalizeSortLabel(rawText) ?: continue
            if (key in result) continue
            val rawHref = a.attr("href").trim()
            if (rawHref.isEmpty() || rawHref.startsWith("#") || rawHref.startsWith("javascript:", true)) continue
            val resolved = resolveUrl(a.absUrl("href").ifBlank { rawHref }, pageUrl)
            if (!isConfigured(resolved) || originOf(resolved) != origin) continue
            val path = runCatching { URI(resolved).path.orEmpty() }.getOrDefault("")
            if (FILTER_LINK_NOISE_PATH.containsMatchIn(path)) continue
            result[key] = resolved
        }
        return result
    }

    private fun extractFilterLinks(doc: org.jsoup.nodes.Document, pageUrl: String): Map<String, String> {
        val origin = originOf(pageUrl)
        if (origin.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        val groups = listOf(
            ".tabs a[href], .sub-menu a[href], .filter-bar a[href], .filters a[href], .sort-bar a[href], .category-bar a[href], .latest-section a[href]",
            "nav a[href], .tags a[href], .tag-list a[href]",
        )
        for (selector in groups) {
            for (a in doc.select(selector)) {
                val rawText = a.text().trim()
                if (rawText.isEmpty() || rawText.length > 8) continue
                val key = normalizeFilterLabel(rawText) ?: continue
                if (key in result) continue
                val rawHref = a.attr("href").trim()
                if (rawHref.isEmpty() || rawHref.startsWith("#") || rawHref.startsWith("javascript:", true)) continue
                val resolved = resolveUrl(a.absUrl("href").ifBlank { rawHref }, pageUrl)
                if (!isConfigured(resolved)) continue
                if (originOf(resolved) != origin) continue
                val path = runCatching { URI(resolved).path.orEmpty() }.getOrDefault("")
                if (FILTER_LINK_NOISE_PATH.containsMatchIn(path)) continue
                result[key] = resolved
            }
        }
        return result
    }

    internal fun parseDetailHtml(
        html: String,
        fallbackItem: ExtCatalogItem,
        pageUrl: String,
        forPlugin: Boolean = false,
    ): ExtCatalogDetail {
        val doc = Jsoup.parse(html, pageUrl)
        val titleHeading = doc.selectFirst("h2.title:has(.current-title), h2.title:has(.origin-title)")
        val titleElement = if (forPlugin && titleHeading != null) titleHeading else doc.selectFirst("h1, h2.title, .video-title, .detail-title")
        val rawTitle = if (forPlugin && titleHeading != null) {
            (titleHeading.selectFirst(".current-title")?.text()?.trim()
                ?.ifBlank { titleHeading.selectFirst(".origin-title")?.text()?.trim().orEmpty() })
                ?: titleHeading.text().replace("显示原标题", "").replace("顯示原標題", "").trim()
        } else {
            titleElement?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty().ifBlank { fallbackItem.title }
        }
        val codeStrong = titleHeading?.select("strong")?.firstOrNull()?.text()?.trim().orEmpty()
        val code = fallbackItem.code.ifBlank {
            extractCatalogCode(codeStrong, rawTitle, forPlugin)
        }

        val metaPairs = mutableListOf<Pair<String, String>>()
        val seenKeys = HashSet<String>()
        val labeledMetaBlocks = mutableListOf<Pair<String, Element>>()
        val metaContainers = doc.select(".movie-panel-info, .video-meta-panel, .detail-info, .meta-panel")
            .filterNot { it.isChromeOrNav() }
        val metaBlocks = if (metaContainers.isNotEmpty()) {
            metaContainers.flatMap { it.select(".panel-block, .meta-row, tr") }
        } else {
            doc.select(".panel-block, .meta-row, tr").filterNot { it.isChromeOrNav() }
        }
        for (block in metaBlocks) {
            val label = block.selectFirst("strong, th, .meta-label")?.text()
                ?.trim()?.trimEnd(':', '：').orEmpty()
            if (label.isEmpty() || label.length > 16) continue
            val valueEl = block.selectFirst(".value, td, .meta-value")
            val value = valueEl?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                .ifBlank {
                    block.text().substringAfter(label).trim().trimStart(':', '：').trim()
                }
            if (value.isEmpty() || value.length > 160 || value == label) continue
            if (isPromoNoise(label, value)) continue
            if (forPlugin && canonicalMetaKey(label) == "code") {
                // 番号行（ID/番號）由卡片上方独立展示，元信息列表不再重复列出
                labeledMetaBlocks += label to block
                seenKeys.add("code")
                continue
            }
            labeledMetaBlocks += label to block
            val canonicalKey = canonicalMetaKey(label)
            if (seenKeys.add(canonicalKey)) {
                metaPairs += (if (forPlugin) displayMetaLabel(label) else label) to value
            }
        }
        for (dt in doc.select("dt").filterNot { it.isChromeOrNav() }) {
            val label = dt.text().trim().trimEnd(':', '：')
            val dd = dt.nextElementSibling()?.takeIf { it.tagName() == "dd" } ?: continue
            val value = dd.text().replace(Regex("\\s+"), " ").trim()
            if (label.isEmpty() || value.isEmpty() || isPromoNoise(label, value)) continue
            labeledMetaBlocks += label to dd
            val canonicalKey = canonicalMetaKey(label)
            if (seenKeys.add(canonicalKey)) {
                metaPairs += (if (forPlugin) displayMetaLabel(label) else label) to value
            }
        }

        // 优先从详情元数据「類別/標籤」行提取真实分类与链接，再兜底扫描正文区域（严禁扫入导航栏）
        val metaLinks = LinkedHashMap<String, String>()
        val tagLinks = LinkedHashMap<String, String>()
        labeledMetaBlocks.forEach { (label, block) ->
            val valueEl = block.selectFirst(".value, td, .meta-value") ?: block
            val anchors = valueEl.select("a[href]")
            anchors.forEach { a ->
                val text = a.text().replace(Regex("\\s+"), " ").trim()
                val rawHref = a.absUrl("href").ifBlank { a.attr("href").trim() }
                val resolved = resolveUrl(rawHref, pageUrl)
                if (text.isNotEmpty() && (resolved.startsWith("http://", true) || resolved.startsWith("https://", true))) {
                    metaLinks.putIfAbsent("$label|$text", resolved)
                    if (TAG_LABEL_REGEX.matches(label)) {
                        tagLinks.putIfAbsent(text, resolved)
                    }
                }
            }
            if (anchors.size == 1) {
                val singleVal = valueEl.text().replace(Regex("\\s+"), " ").trim()
                val onlyHref = resolveUrl(anchors[0].absUrl("href").ifBlank { anchors[0].attr("href").trim() }, pageUrl)
                if (singleVal.isNotEmpty() && (onlyHref.startsWith("http://", true) || onlyHref.startsWith("https://", true))) {
                    metaLinks.putIfAbsent("$label|$singleVal", onlyHref)
                }
            }
        }
        val metaTags = extractMetaTagValues(labeledMetaBlocks)
        val tags = (
            metaTags.ifEmpty {
                doc.select(".tags a, .tag-list a, .chip, a[href*='/tags/'], a[href*='/genre/']")
                    .filterNot { it.isChromeOrNav() }
                    .mapNotNull { el ->
                        val rawHref = el.absUrl("href").ifBlank { el.attr("href").trim() }
                        val hrefLower = rawHref.lowercase(Locale.ROOT)
                        if (hrefLower.endsWith("/tags") || hrefLower.endsWith("/tags/") || hrefLower.endsWith("/genre") || hrefLower.endsWith("/genre/")) {
                            return@mapNotNull null
                        }
                        val labelText = el.text().trim().takeIf { it.length in 1..24 && it.lowercase(Locale.ROOT) !in NON_ACTOR_LABELS }
                            ?: return@mapNotNull null
                        val resolved = resolveUrl(rawHref, pageUrl)
                        if (resolved.startsWith("http://", true) || resolved.startsWith("https://", true)) {
                            tagLinks.putIfAbsent(labelText, resolved)
                        }
                        labelText
                    }
            }
            ).distinct()

        val (cover, detailStills) = extractGallery(doc, pageUrl, fallbackItem.coverUrl, forPlugin)
        val stills = detailStills.ifEmpty { fallbackItem.stillUrls }

        val description = doc.selectFirst(".overview, .description, .summary, .video-desc")
            ?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            .ifBlank { doc.selectFirst("meta[name=description]")?.attr("content")?.trim().orEmpty() }
            .take(400)

        val rawMagnets = parseMagnets(doc, html, rawTitle)
        val magnets = if (forPlugin) rawMagnets.map { m ->
            val rawTitle = m.title.trim()
            val cleanedName = cleanMagnetDisplayName(rawTitle)
            val stripSize = if (m.sizeText.isNotBlank()) cleanedName.replace(m.sizeText, "").replace(Regex("\\s*[-–—,，]?\\s*\\d+(?:\\.\\d+)?\\s*(?:GB|MB|GiB|MiB|TB|TiB)\\s*(?:,\\s*\\d+\\s*(?:files?|個文件|个文件))?$", RegexOption.IGNORE_CASE), "").trim(' ', '-', '–', '—', ',', '，') else cleanedName
            val finalTitle = stripSize.removeSuffix(".torrent").trim().ifBlank { currentItemTitleFallback(fallbackItem, code) }
            m.copy(magnet = cleanMagnetDisplayName(m.magnet), title = finalTitle)
        } else rawMagnets

        // 解析详情页评分与人数（未命中时回退列表条目；支持 4.42 分等两位小数）
        val ratingMetaText = metaPairs.filter { it.first == "评分" || it.first.equals("rating", true) || it.first.contains("評分") || it.first.contains("评分") }.joinToString(" ") { it.second }
        val detailRating: Float
        val detailRatingCount: Int
        if (forPlugin) {
            val scoreBlock = metaPairs.filter { it.first == "评分" || it.first.equals("rating", true) || it.first.contains("評分") || it.first.contains("评分") }.joinToString(" ") { it.second }
                .ifBlank { doc.select(".score").firstOrNull { !it.isChromeOrNav() }?.text().orEmpty() }
            val (nr, nc) = parseNormalizedRating(scoreBlock, 0f)
            detailRating = (nr.takeIf { it > 0f } ?: fallbackItem.rating).let { if (it in 0.1f..10f) it else fallbackItem.rating }
            detailRatingCount = (nc.takeIf { it > 0 } ?: fallbackItem.ratingCount).coerceAtLeast(0)
        } else {
            val detailScoreText = doc.select(".score, .rating, .rate").filterNot { it.isChromeOrNav() }.joinToString(" ") { it.text() } + " " + ratingMetaText
            val detailRatingAttr = doc.selectFirst("[data-rating]")?.attr("data-rating")?.trim().orEmpty()
            detailRating = (detailRatingAttr.toFloatOrNull()
                ?: RATING_REGEX.find(detailScoreText)?.groupValues?.getOrNull(1)?.toFloatOrNull()
                ?: fallbackItem.rating)
                .let { if (it in 0.1f..10f) it else fallbackItem.rating }
            val detailCountText = doc.select(".rating-count, .score-count, .votes, .score, .rating").filterNot { it.isChromeOrNav() }
                .joinToString(" ") { it.text() } + " " + ratingMetaText
            val detailCountAttr = doc.selectFirst("[data-rating-count]")?.attr("data-rating-count")?.trim().orEmpty()
            detailRatingCount = (detailCountAttr.toIntOrNull()
                ?: RATING_COUNT_REGEX.find(detailCountText)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: fallbackItem.ratingCount).coerceAtLeast(0)
        }

        // 解析演职/主创卡片：优先结构化演员区 → 详情元数据「演員/演员/主演」行 → 正文非导航 /actors/ 链接（剔除有碼/無碼/歐美等分类导航词）
        val avatarLocaleHint = buildString {
            append(rawTitle)
            metaPairs.forEach { (label, value) ->
                if (AVATAR_LOCALE_LABEL_REGEX.containsMatchIn(label)) {
                    append(' ')
                    append(value)
                }
            }
        }
        val preferJpgAvatar = JAPANESE_CHAR_REGEX.containsMatchIn(avatarLocaleHint)
        val actors = extractDetailActors(
            doc = doc,
            labeledMetaBlocks = labeledMetaBlocks,
            pageUrl = pageUrl,
            coverUrl = cover,
            preferJpgAvatar = preferJpgAvatar,
        )

        // 解析演员其他参演作品（「她们还出演过」：兼容 TA(們)還出演過 / TA(们)还出演过 等标题与 .tile-item 结构）
        val actorItems = mutableListOf<ExtCatalogItem>()
        val seenActorItems = HashSet<String>()
        val cleanSelfKey = pageUrl.substringBefore('?').trimEnd('/')
        seenActorItems += pageUrl
        seenActorItems += cleanSelfKey
        val actorSectionCards = if (forPlugin) selectRecommendationSection(doc, actorSection = true) else emptyList()
        if (actorSectionCards.isNotEmpty()) {
            actorSectionCards.forEach { card ->
                val rel = extractRecommendationTile(card, pageUrl, portraitCover = true) ?: return@forEach
                if (seenActorItems.add(rel.detailUrl)) actorItems += rel
            }
        } else {
            doc.select(".actor-movies .item, .co-star .item, .same-actor .item, [data-section=actor-movies] .item, [data-section=actor-movies] .poster-item")
                .forEach { card ->
                    val rel = extractCardItem(card, pageUrl) ?: return@forEach
                    if (seenActorItems.add(rel.detailUrl)) actorItems += rel
                }
        }

        // 解析相关推荐条目（「你可能喜欢」：兼容 你可能也喜歡 / 你可能也喜欢 / You may also like）
        val relatedItems = mutableListOf<ExtCatalogItem>()
        val seenRelated = HashSet<String>()
        seenRelated += pageUrl
        seenRelated += cleanSelfKey
        val relatedSectionCards = if (forPlugin) selectRecommendationSection(doc, actorSection = false) else emptyList()
        if (relatedSectionCards.isNotEmpty()) {
            relatedSectionCards.forEach { card ->
                val rel = extractRecommendationTile(card, pageUrl, portraitCover = true) ?: return@forEach
                if (seenRelated.add(rel.detailUrl)) relatedItems += rel
            }
        } else {
            doc.select(".related-movies .item, .recommendations .item, .similar .item, [data-section=related] .item, [data-section=related] .poster-item")
                .forEach { card ->
                    val rel = extractCardItem(card, pageUrl) ?: return@forEach
                    if (seenRelated.add(rel.detailUrl)) relatedItems += rel
                }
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

        val detailLtx = fallbackItem.isLtx ||
            magnets.any { it.isLtx } ||
            doc.select(".tag-can-play, .movie-panel-info .tag, .video-meta-panel .tag")
                .any { !it.isChromeOrNav() && it.text().contains("LTX", ignoreCase = true) } ||
            tags.any { LTX_REGEX.containsMatchIn(it) }
        val detailHas4k = fallbackItem.is4k ||
            magnets.any { UHD_4K_REGEX.containsMatchIn(it.title + " " + it.tags.joinToString(" ")) }
        val detailIsHd = fallbackItem.isHd || detailHas4k || magnets.any { it.isHd }
        val mergedItem = fallbackItem.copy(
            code = code.ifBlank {
                labeledMetaBlocks.firstOrNull { (lbl, _) -> canonicalMetaKey(lbl) == "code" }
                    ?.second?.selectFirst(".value, td, .meta-value")?.text()?.let { v ->
                        extractCatalogCode(v, v, forPlugin)
                    }
            }.orEmpty().ifBlank { code },
            title = if (forPlugin) cleanDisplayTitle(rawTitle, code) else rawTitle,
            coverUrl = cover.ifBlank { fallbackItem.coverUrl },
            sampleUrls = stills,
            detailUrl = pageUrl.substringBefore('#'),
            referer = pageUrl,
            rating = detailRating,
            ratingCount = detailRatingCount,
            hasMagnet = magnets.isNotEmpty() || fallbackItem.hasMagnet,
            hasSub = fallbackItem.hasSub || magnets.any { it.hasSub },
            isHd = detailIsHd,
            is4k = detailHas4k,
            isLtx = detailLtx,
        )
        return ExtCatalogDetail(
            item = mergedItem,
            metaPairs = metaPairs.take(12),
            metaLinks = metaLinks,
            tags = tags,
            tagLinks = tagLinks,
            galleryUrls = (if (forPlugin) mergedItem.stillUrls.ifEmpty { mergedItem.previewImages.take(1) } else mergedItem.previewImages).take(24),
            description = description,
            magnets = magnets,
            rating = detailRating,
            ratingCount = detailRatingCount,
            actors = actors.take(16),
            actorItems = actorItems.take(16),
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
            val key = ResourceLinkTools.extractInfoHash(href) ?: href.lowercase(Locale.ROOT)
            if (!seen.add(key)) continue
            val row = generateSequence(a.parent()) { it.parent() }
                .take(6)
                .firstOrNull { el ->
                    el.hasAttr("data-type") && el.attr("data-type") == "magnet" ||
                        (el.hasClass("item") && el.parent()?.id() == "magnets-content")
                }
                ?: generateSequence(a.parent()) { it.parent() }
                    .take(4)
                    .firstOrNull { el ->
                        el.tagName() in setOf("tr", "li", "div", "article") &&
                            el.text().length in 4..600 &&
                            el.select("a[href^=magnet:]").size <= 2
                    }
                ?: a.parent()
            val rowText = row?.text().orEmpty()
            val title = row?.selectFirst(".magnet-name .name, .name, .title, .filename")?.ownText()?.trim().orEmpty()
                .ifBlank { row?.selectFirst(".magnet-name .name, .name")?.text()?.trim().orEmpty() }
                .ifBlank { a.selectFirst(".name")?.text()?.trim().orEmpty() }
                .ifBlank { a.attr("title").trim() }
                .ifBlank {
                    a.text().trim().takeUnless { it.equals("下载", true) || it.equals("复制", true) || it.equals("magnet", true) }.orEmpty()
                }
                .ifBlank { fallbackTitle }
            val sizeText = row?.selectFirst(".meta, .size")?.text()?.let {
                SIZE_REGEX.find(it)?.groupValues?.getOrNull(1)
            } ?: SIZE_REGEX.find(rowText)?.groupValues?.getOrNull(1).orEmpty()
            val dateText = row?.selectFirst(".time, .date")?.text()?.let { normalizeDateText(it) }.orEmpty()
            .ifBlank { normalizeDateText(rowText) }
            val rawTags = row?.select(".tags > span, .tags > *, .tag, .badge, .label")
                ?.map { it.text().replace(Regex("\\s+"), " ").trim() }
                ?.filter { it.length in 1..16 && it.isNotBlank() }
                .orEmpty()
            val normalizedTags = rawTags.mapNotNull { t ->
                when {
                    t.equals("Subtitle", true) || t.equals("SUB", true) || t.equals("CnSub", true) ||
                        t.contains("字幕") || t.contains("中字") -> "字幕"
                    t.equals("HD", true) || t.contains("高清") -> "高清"
                    t.contains("LTX", true) -> "LTX"
                    UHD_4K_REGEX.containsMatchIn(t) -> "4K"
                    t.equals("下载", true) || t.equals("下載", true) || t.equals("复制", true) || t.equals("複製", true) -> null
                    else -> t.take(12)
                }
            }.distinct().take(6)
            val tagCombined = rawTags.joinToString(" ")
            val combined = "$title $tagCombined"
            val isHd = HD_REGEX.containsMatchIn(combined)
            val hasSub = SUB_REGEX.containsMatchIn(combined)
            val isLtx = LTX_REGEX.containsMatchIn(combined) || rawTags.any { it.contains("LTX", ignoreCase = true) }
            result += ExtCatalogMagnet(
                title = title,
                magnet = href,
                sizeText = sizeText,
                dateText = dateText,
                tags = normalizedTags,
                isHd = isHd,
                hasSub = hasSub,
                isLtx = isLtx,
            )
        }

        // 兜底：扫描 HTML 内嵌的纯文本磁力链接
        if (result.isEmpty()) {
            MAGNET_REGEX.findAll(rawHtml).forEach { match ->
                val href = match.value.replace("&amp;", "&").trim()
                val key = ResourceLinkTools.extractInfoHash(href) ?: href.lowercase(Locale.ROOT)
                if (seen.add(key)) {
                    result += ExtCatalogMagnet(title = fallbackTitle, magnet = href)
                }
            }
        }
        return result
    }

    private fun Element.isChromeOrNav(): Boolean {
        val chain = sequenceOf(this) + parents().asSequence()
        return chain.any { node ->
            val tag = node.tagName().lowercase(Locale.ROOT)
            if (tag in CHROME_TAGS) {
                if (tag == "nav") {
                    val clsLower = node.classNames().map { it.lowercase(Locale.ROOT) }
                    // nav.panel 是 Bulma 信息面板（含番号/评分/片商/演员），不属于导航栏
                    val isPanel = node.hasClass("panel") || "panel" in clsLower
                    if (!isPanel) return@any true
                } else {
                    return@any true
                }
            }
            val role = node.attr("role").lowercase(Locale.ROOT)
            if (role == "navigation" || role == "menu" || role == "menubar") return@any true
            node.classNames().any { cls -> cls.lowercase(Locale.ROOT) in CHROME_CLASSES }
        }
    }

    private fun canonicalMetaKey(label: String): String = when {        label.contains("番號") || label.contains("番号") || label.contains("編號") || label.contains("编号") ||
            label.equals("id", true) || label.equals("code", true) -> "code"
        label.contains("評分") || label.contains("评分") || label.equals("rating", true) -> "rating"
        label.contains("類別") || label.contains("类别") || label.contains("分類") || label.contains("分类") || TAG_LABEL_REGEX.matches(label) -> "tags"
        label.contains("演員") || label.contains("演员") || label.contains("主演") || ACTOR_LABEL_REGEX.matches(label) -> "actors"
        label.contains("發行") || label.contains("发行") || label.equals("publisher", true) ||
            label.equals("label", true) || label.equals("maker", true) || label.equals("片商") || label.equals("廠商") -> "publisher"
        label.contains("導演") || label.contains("导演") || label.equals("director", true) -> "director"
        label.contains("時長") || label.contains("时长") || label.equals("duration", true) -> "duration"
        label.contains("日期") || label.equals("date", true) || label.equals("released date", true) || label.equals("release date", true) -> "date"
        else -> label.lowercase(Locale.ROOT)
    }

    /** 英文页面元信息标签映射为统一中文展示名（编号行已单独过滤）。 */
    private fun displayMetaLabel(label: String): String = when (canonicalMetaKey(label)) {
        "rating" -> "评分"
        "tags" -> "标签"
        "actors" -> "演员"
        "publisher" -> "片商"
        "director" -> "导演"
        "duration" -> "时长"
        "date" -> "发行日期"
        else -> label
    }

    private fun isPromoNoise(label: String, value: String): Boolean {
        if (PROMO_SPAM_REGEX.containsMatchIn(value)) return true
        if ((label == "名稱" || label == "名称") && (value.contains('?') || value.contains('？'))) return true
        return false
    }

    private fun cleanActorName(raw: String): String =
        raw.replace(Regex("[♀♂]+"), "").replace(Regex("\\s+"), " ").trim().trim(',', '，', '、', '/', '|')

    private fun isValidActorCandidate(name: String, href: String): Boolean {
        if (name.isEmpty() || name.length > 28) return false
        if (name.lowercase(Locale.ROOT) in NON_ACTOR_LABELS) return false
        if (href.contains("/actors/", ignoreCase = true)) {
            val tail = href.substringAfter("/actors/", "").substringBefore('?').substringBefore('/').trim().lowercase(Locale.ROOT)
            if (tail in NON_ACTOR_PATH_SEGMENTS) return false
        }
        return true
    }

    private fun extractMetaTagValues(labeledMetaBlocks: List<Pair<String, Element>>): List<String> {
        val result = mutableListOf<String>()
        labeledMetaBlocks.forEach { (label, block) ->
            if (!TAG_LABEL_REGEX.matches(label)) return@forEach
            val valueEl = block.selectFirst(".value, td, .meta-value") ?: block
            val linkTexts = valueEl.select("a").map { it.text().trim() }.filter { it.length in 1..24 }
            if (linkTexts.isNotEmpty()) {
                result += linkTexts
            } else {
                val raw = valueEl.text().substringAfter(label).trim().trimStart(':', '：').trim()
                raw.split(',', '，', '、', '/').map { it.trim() }.filter { it.length in 1..24 }.forEach { result += it }
            }
        }
        return result.distinct()
    }

    internal fun originOf(url: String): String {
        val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return ""
        if (scheme != "http" && scheme != "https") return ""
        val authority = uri.rawAuthority?.takeIf { it.isNotBlank() } ?: return ""
        return "$scheme://$authority"
    }

    internal fun extractActorId(profileUrl: String): String {
        val seg = ACTOR_ID_REGEX.find(profileUrl)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        if (seg.length < 2 || seg.lowercase(Locale.ROOT) in NON_ACTOR_PATH_SEGMENTS) return ""
        if (seg.contains("..") || seg.any { it.isWhitespace() }) return ""
        return seg
    }

    internal fun deriveAvatarUrl(coverUrl: String, profileUrl: String, preferJpg: Boolean): String {
        val origin = originOf(coverUrl)
        val actorId = extractActorId(profileUrl)
        if (origin.isEmpty() || actorId.isEmpty()) return ""
        val prefix = actorId.take(2).lowercase(Locale.ROOT)
        val ext = if (preferJpg) "jpg" else "jpeg"
        return "$origin/avatars/$prefix/$actorId.$ext"
    }

    /** 仅对 `/avatars/` 路径的 `.jpg` / `.jpeg` 推导地址生成互换回退 URL。 */
    fun alternateAvatarUrl(url: String): String {
        if (!url.contains("/avatars/", ignoreCase = true)) return ""
        val suffixStart = url.indexOfFirst { it == '?' || it == '#' }.takeIf { it >= 0 } ?: url.length
        val path = url.substring(0, suffixStart)
        val suffix = url.substring(suffixStart)
        return when {
            path.endsWith(".jpg", ignoreCase = true) -> path.dropLast(4) + ".jpeg" + suffix
            path.endsWith(".jpeg", ignoreCase = true) -> path.dropLast(5) + ".jpg" + suffix
            else -> ""
        }
    }

    private fun extractDetailActors(
        doc: org.jsoup.nodes.Document,
        labeledMetaBlocks: List<Pair<String, Element>>,
        pageUrl: String,
        coverUrl: String,
        preferJpgAvatar: Boolean,
    ): List<ExtCatalogActor> {
        val actors = mutableListOf<ExtCatalogActor>()
        val seen = HashSet<String>()

        val genderOrder = mutableMapOf<String, Int>()

        fun addIfValid(rawName: String, avatarUrl: String, rawHref: String, genderRank: Int = 1) {
            val name = cleanActorName(rawName)
            if (!isValidActorCandidate(name, rawHref) || !seen.add(name)) return
            val profileUrl = if (rawHref.isNotBlank()) resolveUrl(rawHref, pageUrl) else ""
            val resolvedAvatar = avatarUrl.ifBlank {
                // 头像判定按演员本人姓名或影片标题/元数据是否含日文（官方规则）
                val useJpg = preferJpgAvatar || JAPANESE_CHAR_REGEX.containsMatchIn(name)
                deriveAvatarUrl(coverUrl, profileUrl, useJpg)
            }
            genderOrder[name] = genderRank
            actors += ExtCatalogActor(
                name = name,
                avatarUrl = resolvedAvatar,
                profileUrl = profileUrl,
            )
        }

        // 策略 1：元数据「演員 / 演员 / 主演」行（最精确，能拿到女优标记 actor-female 与去重链接）
        labeledMetaBlocks.forEach { (label, block) ->
            if (!ACTOR_LABEL_REGEX.matches(label)) return@forEach
            val valueEl = block.selectFirst(".value, td, .meta-value") ?: block
            val links = valueEl.select("a[href*='/actors/']")
            if (links.isNotEmpty()) {
                links.forEach { a ->
                    val cls = a.className()
                    val rank = when {
                        cls.contains("female") -> 0
                        cls.contains("male") -> 1
                        else -> 1
                    }
                    val avatar = extractAvatarFromElement(a, pageUrl)
                    addIfValid(a.attr("title").ifBlank { a.text() }, avatar, a.attr("href").trim(), rank)
                }
            } else {
                val rawText = valueEl.text().substringAfter(label).trim().trimStart(':', '：').trim()
                rawText.split(',', '，', '、', '/').forEach { part ->
                    addIfValid(part, "", "", 1)
                }
            }
        }

        // 策略 2：结构化演员卡片容器（兼容 img 与 span.avatar 背景图，严禁扫入导航栏）
        if (actors.isEmpty()) {
            doc.select(".actor-list .actor, .actor-list a, .performers .item, .cast-list .item, .actors a")
                .filterNot { it.isChromeOrNav() }
                .forEach { el ->
                    val link = if (el.tagName() == "a") el else el.selectFirst("a[href]")
                    val name = el.selectFirst(".name, .actor-name")?.text()?.trim().orEmpty()
                        .ifBlank { el.attr("title").trim() }
                        .ifBlank { el.text() }
                    val avatar = extractAvatarFromElement(el, pageUrl)
                    val href = link?.attr("href")?.trim().orEmpty()
                    addIfValid(name, avatar, href)
                }
        }

        // 策略 3：仅在未命中上述明确来源时，才扫描正文非导航区的 /actors/<id> 链接，且剔除分类/榜单索引词
        if (actors.isEmpty()) {
            doc.select("a[href*='/actors/']")
                .filterNot { it.isChromeOrNav() }
                .forEach { a ->
                    val avatar = extractAvatarFromElement(a, pageUrl)
                    addIfValid(a.attr("title").ifBlank { a.text() }, avatar, a.attr("href").trim())
                }
        }
        // 女优优先排序（稳定排序保留原始顺序）
        return actors.sortedBy { genderOrder[it.name] ?: 1 }
    }

    private fun pageDataTitleHint(doc: org.jsoup.nodes.Document): String = doc.title()

    private fun extractAvatarFromElement(el: Element, pageUrl: String): String {
        el.selectFirst("img")?.let { img ->
            val src = extractImageUrl(img, pageUrl)
            if (src.isNotBlank()) return src
        }
        el.selectFirst("span.avatar, .avatar, .actor-avatar")?.let { avatarEl ->
            val bg = extractBgImageUrl(avatarEl, pageUrl)
            if (bg.isNotBlank()) return bg
        }
        return extractBgImageUrl(el, pageUrl)
    }

    private fun extractBgImageUrl(el: Element, pageUrl: String): String {
        val style = el.attr("style")
        val fromStyle = CSS_BG_URL_REGEX.find(style)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val raw = fromStyle.takeIf { it.isNotEmpty() && !it.startsWith("data:", true) }
            ?: listOf("data-bg", "data-background", "data-background-image")
                .firstNotNullOfOrNull { attr ->
                    el.attr(attr).trim().takeIf { it.isNotEmpty() && !it.startsWith("data:", true) }
                }.orEmpty()
        return if (raw.isNotEmpty()) resolveUrl(raw, pageUrl) else ""
    }

    private fun extractCardItem(
        card: Element,
        pageUrl: String,
        forceLatest: Boolean = false,
        forPlugin: Boolean = false,
    ): ExtCatalogItem? {
        val anchor = card.select("a[href]").firstOrNull { a ->
            val href = a.absUrl("href").ifBlank { a.attr("href") }
            href.startsWith("http://", true) || href.startsWith("https://", true)
        } ?: return null
        val detailUrl = anchor.absUrl("href").ifBlank { anchor.attr("href") }.trim()
        val img = card.selectFirst("img") ?: return null
        val coverUrl = extractImageUrl(img, pageUrl)
        if (coverUrl.isBlank()) return null

        if (!forPlugin) {
            val codeEl = card.selectFirst(".code, .video-title strong, strong")
            val rawTitle = card.selectFirst(".video-title, .title, h2, h3, .name")
                ?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
                .ifBlank { anchor.attr("title").trim() }
                .ifBlank { img.attr("alt").trim() }
            if (rawTitle.isBlank()) return null
            val code = codeEl?.text()?.trim()?.let { CODE_REGEX.find(it)?.groupValues?.getOrNull(1) }
                ?: CODE_REGEX.find(rawTitle)?.groupValues?.getOrNull(1) ?: ""
            val date = card.selectFirst(".meta, .date, time")?.text()?.let { DATE_REGEX.find(it)?.groupValues?.getOrNull(1) }
                ?: DATE_REGEX.find(card.text())?.groupValues?.getOrNull(1).orEmpty()
            val tags = card.select(".badge, .tag, .label, .sub, .tags span, .meta-tags span, .video-tags span")
                .mapNotNull { it.text().replace(Regex("\\s+"), " ").trim().take(16).takeIf(String::isNotEmpty) }
                .distinct()
            val canPlayTags = card.select(".cover .tag-can-play, .tag-can-play")
                .mapNotNull { it.text().replace(Regex("\\s+"), " ").trim().takeIf(String::isNotEmpty) }
            val badge = tags.firstOrNull()?.take(10).orEmpty()
            val samples = extractSampleUrls(card, coverUrl, pageUrl)
            val ratingAttr = card.attr("data-rating").trim()
            val ratingText = card.selectFirst(".score, .rating, .rate")?.text().orEmpty()
            val rating = (ratingAttr.toFloatOrNull() ?: RATING_REGEX.find(ratingText)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: 0f)
                .let { if (it in 0.1f..10f) it else 0f }
            val countText = card.select(".rating-count, .score-count, .votes, .score, .rating").joinToString(" ") { it.text() }
            val ratingCount = (card.attr("data-rating-count").trim().toIntOrNull()
                ?: RATING_COUNT_REGEX.find(countText)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0).coerceAtLeast(0)
            val category = card.attr("data-category").trim().ifBlank { card.selectFirst(".category")?.text()?.trim().orEmpty() }.take(16)
            val tagCombined = buildString {
                append(rawTitle).append(' ').append(category).append(' ')
                tags.forEach { append(it).append(' ') }
                canPlayTags.forEach { append(it).append(' ') }
            }
            val isLtx = card.attr("data-ltx").equals("true", true) ||
                canPlayTags.any { it.contains("LTX", ignoreCase = true) } ||
                tags.any { it.contains("LTX", ignoreCase = true) }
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
                hasSub = card.attr("data-sub").equals("true", true) || SUB_REGEX.containsMatchIn(tagCombined),
                category = category,
                isLatest = forceLatest || card.attr("data-latest").equals("true", true),
                tags = tags,
                isHd = card.attr("data-hd").equals("true", true) || HD_REGEX.containsMatchIn(tagCombined),
                is4k = card.attr("data-4k").equals("true", true) || UHD_4K_REGEX.containsMatchIn(tagCombined),
                hasMagnet = card.flag("data-magnet") ?: (isLtx || MAGNET_BADGE_REGEX.containsMatchIn(tagCombined)),
                isLtx = isLtx,
            ).withFilterFlags(card)
        }

        val codeEl = card.selectFirst(".code, .video-title strong, strong")
        val rawCode = codeEl?.text()?.trim().orEmpty()
        val titleText = card.selectFirst(".video-title, .title, h2, h3, .name")
            ?.text()?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
            .ifBlank { anchor.attr("title").trim() }
            .ifBlank { img.attr("alt").trim() }
        if (titleText.isBlank()) return null
        val code = extractCatalogCode(rawCode, titleText, forPlugin = true)
        val cleanTitle = cleanDisplayTitle(titleText, code)
        val date = card.selectFirst(".meta, .date, time")?.text()?.let { normalizeDateText(it) }.orEmpty()
            .ifBlank { normalizeDateText(card.text()) }

        val rawTagSpans = card.select(".tags > span, .tags a, .badge, .meta-tags span, .video-tags span, .genres a, [data-tag-name]")
            .map { it.attr("data-tag-name").ifBlank { it.text() }.replace(Regex("\\s+"), " ").trim() }
            .filter { it.length in 1..64 }
            .distinct()
        val canPlayTexts = card.select(".cover .tag-can-play, .tag-can-play")
            .map { it.text().replace(Regex("\\s+"), " ").trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val tagText = rawTagSpans.joinToString(" ")
        val tagHasSub = Regex("字幕|含中字|中字磁|CnSub|Subtitle|\\bSUB\\b", RegexOption.IGNORE_CASE).containsMatchIn(tagText)
        val tagIsLtx = canPlayTexts.any { it.contains("LTX", ignoreCase = true) } ||
            rawTagSpans.any { it.contains("LTX", ignoreCase = true) }
        val tagHasMagnet = tagHasSub || tagIsLtx ||
            Regex("含磁鏈|含磁链|含磁力|下载|下載|磁鏈|磁链|磁力|有资源|有資源|\\bDL\\b", RegexOption.IGNORE_CASE).containsMatchIn(tagText)
        val tagIsHd = Regex("高清|\\bHD\\b|1080|4K|2160", RegexOption.IGNORE_CASE).containsMatchIn(tagText)

        val cleanTags = buildList {
            rawTagSpans.forEach { t ->
                val trimmed = t.trim()
                val mapped = when {
                    trimmed.equals("SUB", ignoreCase = true) || trimmed.equals("Subtitle", ignoreCase = true) ||
                        trimmed.contains("字幕") || trimmed.contains("含中字") || trimmed.contains("CnSub", true) -> "字幕"
                    trimmed.contains("LTX", true) -> "LTX"
                    trimmed.equals("HD", ignoreCase = true) || trimmed.contains("高清") -> "高清"
                    trimmed.equals("DL", ignoreCase = true) || trimmed.endsWith("DL", ignoreCase = true) ||
                        trimmed in listOf("含磁鏈", "含磁链", "含磁力", "可下载", "可下載", "有资源", "有資源") -> "有资源"
                    trimmed.equals("Today", ignoreCase = true) || trimmed.equals("Yesterday", ignoreCase = true) ||
                        trimmed in listOf("今日新種", "今日首种", "今日首種", "今日新种", "昨日新種", "昨日新种") -> "新种"
                    trimmed.isNotBlank() -> trimmed
                    else -> null
                }
                if (mapped != null) add(mapped)
            }
            if (tagIsLtx) add("LTX")
        }.distinct().let { tags ->
            // 有字幕时优先把「字幕」排在标签首位（与原 App Subtitles 优先展示一致）
            val sorted = if ("字幕" in tags) listOf("字幕") + tags.filter { it != "字幕" } else tags
            sorted
        }
        val badge = cleanTags.firstOrNull().orEmpty()

        val ratingAttr = card.attr("data-rating").trim()
        val ratingText = card.selectFirst(".score, .rating, .rate")?.text().orEmpty()
        val (normRating, normCount) = parseNormalizedRating(ratingText, 0f)
        val rating = (ratingAttr.toFloatOrNull()
            ?: normRating.takeIf { it > 0f }
            ?: RATING_REGEX.find(ratingText)?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: 0f)
            .let { if (it in 0.1f..10f) it else 0f }
        val countText = card.select(".rating-count, .score-count, .votes").joinToString(" ") { it.text() } + " " + ratingText
        val ratingCount = (card.attr("data-rating-count").trim().toIntOrNull()
            ?: normCount.takeIf { it > 0 }
            ?: RATING_COUNT_REGEX.find(countText)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0).coerceAtLeast(0)

        val category = card.attr("data-category").trim().ifBlank { card.selectFirst(".category")?.text()?.trim().orEmpty() }.take(16)
        val hasSub = card.flag("data-sub") ?: (tagHasSub || SUB_REGEX.containsMatchIn(tagText) ||
            canPlayTexts.any { "中字" in it || "字幕" in it })
        val is4k = card.attr("data-4k").equals("true", true) || UHD_4K_REGEX.containsMatchIn(tagText)
        val isHd = card.attr("data-hd").equals("true", true) || is4k || tagIsHd
        val isLtx = card.attr("data-ltx").equals("true", true) || tagIsLtx
        val hasMagnet = card.flag("data-magnet") ?: (tagHasMagnet || isHd || isLtx)
        val samples = extractSampleUrls(card, coverUrl, pageUrl)
        return ExtCatalogItem(
            id = detailUrl.hashCode().toString(),
            code = code,
            title = cleanTitle,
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
            tags = cleanTags,
            badgesOnly = card.selectFirst(".genres a, [data-tag-name], a[href*='/tags?'], a[href*='/tags/']") == null,
            isHd = isHd,
            is4k = is4k,
            hasMagnet = hasMagnet,
            isLtx = isLtx,
        ).withFilterFlags(card)
    }

    private fun Element.flag(key: String): Boolean? = when (attr(key).lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }

    private fun ExtCatalogItem.withFilterFlags(card: Element): ExtCatalogItem {
        val preview = card.attr("data-preview-video").trim()
        return copy(
            playable = card.flag("data-playable") ?: (card.selectFirst(".tag-can-play, .is-playable") != null || "可播放" in tags),
            solo = card.flag("data-single") ?: tags.any { it in listOf("单体影片", "單體影片", "单体作品", "單體作品") },
            hasTrailer = card.flag("data-preview-video") ?: (preview.isNotEmpty() || card.selectFirst(".preview-video, video[src], [data-trailer-url]") != null || "含预览视频" in tags),
            hasPictures = card.flag("data-preview-images") ?: (sampleUrls.isNotEmpty() || "含预览图" in tags),
            durationMinutes = catalogDurationMinutes(card.attr("data-duration").ifBlank {
                card.selectFirst(".duration, .runtime, .video-duration")?.text().orEmpty()
            }),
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

    /** Keep cover variants out of the stills, and pair each thumbnail with its full image. */
    private fun extractGallery(doc: Element, pageUrl: String, listCover: String, forPlugin: Boolean = false): Pair<String, List<String>> {
        val covers = linkedSetOf<String>()
        if (listCover.isNotBlank()) covers += (if (forPlugin) wideCoverOf(listCover) else listCover.trim())
        doc.select("img.video-cover, .video-cover img, .cover img, meta[property=og:image], video[poster]").forEach { el ->
            val url = when (el.tagName()) {
                "meta" -> resolveUrl(el.attr("content").trim(), pageUrl)
                "video" -> resolveUrl(el.attr("poster").trim(), pageUrl)
                else -> extractImageUrl(el, pageUrl)
            }
            if (isConfigured(url)) covers += url
        }
        // 额外收集封面域名用于推导演练头像；剧照过滤额外排除与封面同名的 /thumbs/<id>.jpg 变体
        val coverVariants = covers.toMutableSet()
        covers.forEach { c ->
            val wide = wideCoverOf(c)
            if (wide != c) coverVariants += wide
            if (forPlugin) {
                val portrait = portraitCoverOf(c)
                if (portrait != c) coverVariants += portrait
            }
        }

        val indexed = LinkedHashMap<Int, String>()
        val unordered = linkedSetOf<String>()
        val handledImgs = java.util.IdentityHashMap<Element, Boolean>()
        val containers = doc.select(
            ".preview-images, .movie-images, .video-preview, .screenshots, .gallery, .sample-images, .video-samples, #sample-waterfall, .tile-images",
        ).filter { group ->
            if (group.isChromeOrNav()) return@filter false
            // 排除推荐卡片区块（TA(們)還出演過 / 你可能也喜歡 / 通用推荐容器）
            if (group.hasClass("tile-small")) return@filter false
            if (group.closest(".related-movies, .recommendations, .similar, .actor-movies, .co-star") != null) return@filter false
            val hdr = group.closest("article.message, .message, .section, section")?.selectFirst(".message-header")?.text().orEmpty()
            !isRecommendationHeader(hdr)
        }

        containers.forEach { group ->
            group.select("a[href]").forEach aLoop@{ a ->
                val rawHref = a.attr("href").trim()
                if (a.hasClass("preview-video-container") || a.closest(".preview-video-container, .video-player, .trailer, [data-fancybox='video'], .ad-rotation, .sda-content") != null) {
                    a.select("img").forEach { handledImgs[it] = true }
                    return@aLoop
                }
                if (rawHref.startsWith("#") || rawHref.startsWith("javascript:", true)) return@aLoop
                if (a.hasClass("preview-video-container") || a.closest(".preview-video-container, .video-player, .trailer, [data-fancybox='video'], .ad-rotation, .sda-content") != null) return@aLoop // already handled above
                if (hrefLooksLikeVideoPage(rawHref)) return@aLoop
                val link = a.absUrl("href").ifBlank { resolveUrl(rawHref, pageUrl) }
                a.select("img").forEach { handledImgs[it] = true }
                if (!isImageUrl(link)) return@aLoop
                val m = SAMPLE_INDEX_REGEX.find(link.substringAfterLast('/'))
                if (m != null) {
                    val idx = m.groupValues[1].toIntOrNull() ?: 0
                    if (!indexed.containsKey(idx)) indexed[idx] = link.replace("_s_", "_l_")
                } else {
                    unordered += link
                }
            }
            group.select("img").forEach imgLoop@{ img ->
                if (handledImgs.containsKey(img)) return@imgLoop
                val parentA = img.closest("a[href]")
                if (parentA != null) {
                    val ph = parentA.attr("href").trim()
                    if (ph.startsWith("javascript:") || ph.contains("preview-video") || ph.contains("/login")) return@imgLoop
                    if (isImageUrl(parentA.absUrl("href"))) return@imgLoop
                }
                if (img.closest(".avatar, .badge, .icon, .logo, .video-cover, .cover, .trailer, .preview-video-container, .ad-rotation, .sda-content") != null) return@imgLoop
                val src = extractImageUrl(img, pageUrl)
                if (!isImageUrl(src)) return@imgLoop
                val m = SAMPLE_INDEX_REGEX.find(src.substringAfterLast('/'))
                if (m != null) {
                    val idx = m.groupValues[1].toIntOrNull() ?: 0
                    if (!indexed.containsKey(idx)) indexed[idx] = src.replace("_s_", "_l_")
                } else {
                    unordered += src
                }
            }
            sampleAttributes(group, pageUrl).forEach { unordered += it }
        }

        val ordered = LinkedHashSet<String>()
        indexed.toSortedMap().values.forEach { ordered += it }
        unordered.forEach { ordered += it }
        val stills = ordered.filter { it !in covers && it !in coverVariants }
        return covers.firstOrNull().orEmpty() to stills.take(30)
    }

    private fun hrefLooksLikeVideoPage(href: String): Boolean {
        val clean = href.substringBefore('?').substringBefore('#')
        // /v/<id> 作品页链接不算剧照（避免把推荐作品/跳转链接收进来）
        return clean.matches(Regex("(?i).*?/v/[A-Za-z0-9]+$"))
    }

    private val SAMPLE_INDEX_REGEX = Regex("_(?:[ls])_(\\d+)\\.(?:jpe?g|png|webp)$", RegexOption.IGNORE_CASE)

    private fun selectRecommendationSection(doc: org.jsoup.nodes.Document, actorSection: Boolean): List<Element> {
        val explicit = if (actorSection) {
            doc.select(".actor-movies, .co-star, .same-actor, [data-section=actor-movies]").firstOrNull()
        } else {
            doc.select(".related-movies, .recommendations, .similar, [data-section=related]").firstOrNull { el ->
                el.select(".item, .tile-item").isNotEmpty()
            }
        }
        if (explicit != null) {
            val cards = explicit.select(".item, .tile-item")
            if (cards.isNotEmpty()) return cards
        }
        val headers = doc.select(".message-header, h2.title, h3.title, .section-header")
        val matchedHeader = headers.firstOrNull { h ->
            val t = h.text()
            if (actorSection) {
                t.contains("還出演過") || t.contains("还出演过") ||
                    t.contains("They are also starred", ignoreCase = true) ||
                    t.contains("Also starring", ignoreCase = true)
            } else {
                t.contains("你可能也喜歡") || t.contains("你可能也喜欢") ||
                    t.contains("你可能喜歡") || t.contains("你可能喜欢") ||
                    t.contains("You may also like", ignoreCase = true)
            }
        }
        val container = matchedHeader?.closest("article") ?: matchedHeader?.parent()
        if (container != null) {
            val tiles = container.select("a.tile-item, .item, .poster-item")
            if (tiles.isNotEmpty()) return tiles.distinct()
        }
        return emptyList()
    }

    private fun extractRecommendationTile(el: Element, pageUrl: String, portraitCover: Boolean = false): ExtCatalogItem? {
        val anchor = if (el.tagName() == "a") el else el.selectFirst("a.tile-item, a.box, a[href*='/v/'], a[href]")
        val href = anchor?.absUrl("href")?.ifBlank { resolveUrl(anchor.attr("href"), pageUrl) }?.substringBefore('?')
            ?: return null
        if (!href.contains("/v/") || href.contains("/corrections/new") || href.contains("/play")) return null
        val imgEl = el.selectFirst("img") ?: return null
        val rawCover = extractImageUrl(imgEl, pageUrl).ifBlank { imgEl.absUrl("src") }
        val cover = if (portraitCover) portraitCoverOf(rawCover) else rawCover
        if (cover.isBlank()) return null
        val codeRaw = el.selectFirst(".video-number, .code, .video-title strong, strong")?.text()?.trim().orEmpty()
        val rawTitle = el.selectFirst(".video-title, .title, .name")?.text()?.trim().orEmpty()
            .ifBlank { anchor.attr("title").trim() }
        val code = extractCatalogCode(codeRaw, rawTitle, forPlugin = true)
        val title = cleanDisplayTitle(rawTitle, code)
        val tileTagText = el.select(".tags > span, .tag, .badge").joinToString(" ") { it.text() }
        val tileLtx = el.select(".tag-can-play").any { it.text().contains("LTX", ignoreCase = true) } ||
            tileTagText.contains("LTX", ignoreCase = true)
        val tileHasSub = Regex("字幕|含中字|中字|CnSub|Subtitle|\\bSUB\\b", RegexOption.IGNORE_CASE).containsMatchIn(tileTagText)
        val tileIsHd = Regex("高清|\\bHD\\b|1080|4K|2160", RegexOption.IGNORE_CASE).containsMatchIn(tileTagText)
        return ExtCatalogItem(
            id = href.hashCode().toString(),
            code = code,
            title = title.ifBlank { rawTitle },
            coverUrl = cover,
            detailUrl = anchor.absUrl("href").ifBlank { href },
            referer = pageUrl,
            hasSub = tileHasSub,
            isHd = tileIsHd,
            isLtx = tileLtx,
            hasMagnet = el.flag("data-magnet") ?: (tileHasSub || tileIsHd || tileLtx || MAGNET_BADGE_REGEX.containsMatchIn(tileTagText)),
            tags = el.select(".tags > span, .tag, .badge").eachText().distinct(),
            date = el.attr("data-date").ifBlank { el.selectFirst(".meta, .date")?.text().orEmpty() },
        ).withFilterFlags(el)
    }

    private val COMPACT_PLUGIN_CODE_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{1,35}$")

    internal fun extractCatalogCode(rawCode: String, rawTitle: String, forPlugin: Boolean): String {
        val cleanRaw = rawCode.replace(Regex("\\s+"), " ").trim()
        if (forPlugin && COMPACT_PLUGIN_CODE_REGEX.matches(cleanRaw) &&
            cleanRaw.any { it.isDigit() } && !cleanRaw.startsWith("http", ignoreCase = true)
        ) {
            return if (CODE_REGEX.matches(cleanRaw) || FC2_CODE_REGEX.matches(cleanRaw)) {
                cleanRaw.uppercase(Locale.ROOT)
            } else {
                cleanRaw
            }
        }
        if (forPlugin) {
            WESTERN_CODE_REGEX.find(cleanRaw)?.groupValues?.getOrNull(1)?.let { return it }
            WESTERN_CODE_REGEX.find(rawTitle)?.groupValues?.getOrNull(1)?.let { return it }
        }
        FC2_CODE_REGEX.find(cleanRaw)?.groupValues?.getOrNull(1)?.let { return it.uppercase(Locale.ROOT) }
        FC2_CODE_REGEX.find(rawTitle)?.groupValues?.getOrNull(1)?.let { return it.uppercase(Locale.ROOT) }
        CODE_REGEX.find(cleanRaw)?.groupValues?.getOrNull(1)?.let { return it.uppercase(Locale.ROOT) }
        CODE_REGEX.find(rawTitle)?.groupValues?.getOrNull(1)?.let { return it.uppercase(Locale.ROOT) }
        UNCENSORED_CODE_REGEX.find(cleanRaw)?.groupValues?.getOrNull(1)?.let { return it }
        UNCENSORED_CODE_REGEX.find(rawTitle)?.groupValues?.getOrNull(1)?.let { return it }
        return ""
    }

    private fun extractActorFromBox(box: Element, pageUrl: String): ExtCatalogActor? {
        if (box.isChromeOrNav()) return null
        val a = box.selectFirst("a[href*='/actors/']") ?: return null
        // 页面以 locale=en 请求时 <strong> 本身即官方同款原名；兜底取 title 中首个含假名或汉字的名字
        val strongText = a.selectFirst("strong")?.text()?.trim().orEmpty()
        val titleAliases = a.attr("title").split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val name = strongText.ifBlank {
            titleAliases.firstOrNull { JAPANESE_CHAR_REGEX.containsMatchIn(it) }
                ?: titleAliases.firstOrNull().orEmpty()
        }.ifBlank { a.text().trim() }
        val cleanName = name.trim().take(32)
        if (cleanName.isEmpty()) return null
        val profileUrl = a.absUrl("href").ifBlank { resolveUrl(a.attr("href"), pageUrl) }
        val avatar = box.selectFirst("img")?.let { extractImageUrl(it, pageUrl) }.orEmpty()
        return ExtCatalogActor(name = cleanName, avatarUrl = avatar, profileUrl = profileUrl)
    }

    private fun localizeActorGroupTitle(raw: String): String {
        val clean = raw.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return ""
        val lower = clean.lowercase(Locale.ROOT)
        return when {
            lower == "new actresses" || lower.contains("new actress") || clean.contains("新晉") || clean.contains("新晋") -> "新晋女优"
            lower == "monthly" || clean.contains("月榜") -> "月榜热门"
            lower.contains("fanza") || lower.contains("dmm") || lower == "recommend" -> "热门推荐"
            else -> clean.take(24)
        }
    }

    internal fun parseActorRankingHtml(html: String, pageUrl: String): List<ExtCatalogActor> {
        val doc = Jsoup.parse(html, pageUrl)
        val out = mutableListOf<ExtCatalogActor>()
        val seen = HashSet<String>()
        doc.select(".actor-box").forEach { box ->
            val actor = extractActorFromBox(box, pageUrl) ?: return@forEach
            if (!seen.add(actor.profileUrl)) return@forEach
            out += actor
        }
        return out.take(120)
    }

    /**
     * 解析女优/演员浏览页 HTML：
     * - 分组推荐页（如 /actors，包含多个 `h3.title` + `div.actors` 兄弟节点）返回分组列表与平铺列表；
     * - 分类分页页（如 /actors/censored?page=1）返回演员列表与分页状态。
     */
    internal fun parseActorsPageHtml(html: String, pageUrl: String, page: Int = 1): ExtCatalogActorsPage {
        val doc = Jsoup.parse(html, pageUrl)
        val groups = mutableListOf<ExtCatalogActorGroup>()
        val allActors = mutableListOf<ExtCatalogActor>()
        val seenAll = HashSet<String>()

        val firstActorsContainer = doc.select(".actors, #actors").firstOrNull { !it.isChromeOrNav() }
        val parent = firstActorsContainer?.parent()
        if (parent != null) {
            var pendingTitle = ""
            parent.children().forEach { child ->
                if (child.isChromeOrNav()) return@forEach
                val cls = child.className()
                val tag = child.tagName().lowercase(Locale.ROOT)
                val isSectionTitle = !cls.contains("main-title", ignoreCase = true) &&
                    (tag in setOf("h2", "h3", "h4") || child.hasClass("title"))
                if (isSectionTitle) {
                    val t = child.text().replace(Regex("\\s+"), " ").trim()
                    if (t.isNotEmpty() && t.length <= 48) {
                        pendingTitle = t
                    }
                    return@forEach
                }
                if (child.hasClass("actors") || child.id().equals("actors", ignoreCase = true)) {
                    val seenGroup = HashSet<String>()
                    val groupActors = mutableListOf<ExtCatalogActor>()
                    child.select(".actor-box").forEach { box ->
                        val actor = extractActorFromBox(box, pageUrl) ?: return@forEach
                        if (seenGroup.add(actor.profileUrl)) {
                            groupActors += actor
                        }
                        if (seenAll.add(actor.profileUrl)) {
                            allActors += actor
                        }
                    }
                    if (groupActors.isNotEmpty()) {
                        groups += ExtCatalogActorGroup(
                            title = localizeActorGroupTitle(pendingTitle),
                            actors = groupActors.take(120),
                        )
                    }
                    pendingTitle = ""
                }
            }
        }

        if (allActors.isEmpty()) {
            doc.select(".actor-box").forEach { box ->
                val actor = extractActorFromBox(box, pageUrl) ?: return@forEach
                if (seenAll.add(actor.profileUrl)) {
                    allActors += actor
                }
            }
        }

        val effectiveGroups = if (groups.size >= 2 || (groups.size == 1 && groups[0].title.isNotBlank())) {
            groups
        } else {
            emptyList()
        }
        val hasNext = findNextPageUrl(doc, pageUrl, page).isNotBlank()
        return ExtCatalogActorsPage(
            groups = effectiveGroups,
            actors = allActors.take(120),
            page = page.coerceAtLeast(1),
            hasNext = hasNext,
            pageUrl = pageUrl,
        )
    }

    internal fun cleanMagnetDisplayName(raw: String): String {
        var s = raw.trim()
        // 去除站方注入的 [domain] 标签（如 &dn=[site.example] 或 [site.example]文件名.torrent）
        s = s.replace(Regex("(?i)(dn=)%5B[^&%]+%5D"), "$1")
        s = s.replace(Regex("(?i)(dn=)\\[[^&\\]]+\\]"), "$1")
        s = s.replace(Regex("^\\[[a-z0-9.-]+\\.[a-z]{2,}\\]\\s*", RegexOption.IGNORE_CASE), "")
        if (!s.startsWith("magnet:", ignoreCase = true)) {
            // 显示名清洗：去掉体积与文件数后缀（如「6.97GB, 1 file(s)」）、.torrent 后缀
            s = s.replace(Regex("\\s*[-–—,，]?\\s*\\d+(?:\\.\\d+)?\\s*(?:GB|MB|GiB|MiB|TB|TiB)(?:\\s*,\\s*\\d+\\s*(?:files?|個文件|个文件))?$", RegexOption.IGNORE_CASE), "")
            s = s.replace(Regex("\\s*,\\s*\\d+\\s*(?:files?|個文件|个文件)$", RegexOption.IGNORE_CASE), "")
            s = s.trim().removeSuffix(".torrent").trim()
        }
        return s.trim()
    }

    private fun currentItemTitleFallback(item: ExtCatalogItem, code: String): String =
        item.title.ifBlank { code.ifBlank { "磁力" } }

    private fun isRecommendationHeader(text: String): Boolean {
        val t = text.replace(Regex("\\s+"), "")
        if (t.isBlank()) return false
        return t.contains("還出演過") || t.contains("还出演过") ||
            t.contains("你可能也喜歡") || t.contains("你可能也喜欢") ||
            t.contains("你可能喜歡") || t.contains("你可能喜欢") ||
            t.contains("Youmayalsolike", ignoreCase = true) ||
            t.contains("Theyarealsostarred", ignoreCase = true) ||
            t.contains("Also starring", ignoreCase = true)
    }

    private fun sampleAttributes(container: Element, pageUrl: String): List<String> {
        val urls = linkedSetOf<String>()
        for (attr in listOf("data-samples", "data-previews", "data-gallery")) {
            for (el in container.select("[$attr]")) {
                val raw = el.attr(attr).trim()
                val parts = if (raw.startsWith("[")) {
                    val values = runCatching { JSONArray(raw) }.getOrNull() ?: continue
                    (0 until values.length()).mapNotNull { values.opt(it) as? String }
                } else raw.split(',', '|', ';')
                for (part in parts) {
                    val url = resolveUrl(part.trim(), pageUrl)
                    if (isConfigured(url)) urls += url
                }
            }
        }
        return urls.toList()
    }

    private fun extractSampleUrls(container: Element, coverUrl: String, pageUrl: String): List<String> {
        val urls = sampleAttributes(container, pageUrl).toMutableSet()
        container.select("img").forEach { img ->
            if (img.closest(".avatar, .icon, .badge, .logo, .tag, .actor, .cover, .video-cover, .poster") != null) return@forEach
            val resolved = extractImageUrl(img, pageUrl)
            if (isConfigured(resolved)) urls += resolved
        }
        urls.remove(coverUrl)
        return urls.take(12)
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
        val plugin = ExtSourcePluginEngine.activeOrNull()
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", creds.userAgent.ifBlank {
                plugin?.headers?.entries?.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: BROWSER_UA
            })
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        var mergedCookie = creds.cookie
        val sessionCookie = ExtSessionCookieStore.cookieHeaderFor(url)
        if (sessionCookie.isNotEmpty()) {
            mergedCookie = ExtSourcePluginEngine.mergeCookies(mergedCookie, sessionCookie)
        }
        if (plugin != null) {
            plugin.headers.entries.firstOrNull { it.key.equals("Cookie", true) }?.value?.let { pluginCk ->
                mergedCookie = ExtSourcePluginEngine.mergeCookies(pluginCk, mergedCookie)
            }
            if (mergedCookie.isNotBlank()) reqBuilder.header("Cookie", mergedCookie)
        }
        if (mergedCookie.isNotBlank()) reqBuilder.header("Cookie", mergedCookie)
        return CancellableHttp.use(client.newCall(reqBuilder.build())) { res, job ->
            val finalUrl = res.request.url.toString()
            val setCookies = res.headers("Set-Cookie")
            if (setCookies.isNotEmpty() && !ExtSourcePluginEngine.isLoginRedirectUrl(finalUrl)) {
                ExtSessionCookieStore.updateFromResponse(url, mergedCookie, setCookies)
            }
            val body = res.body?.byteStream()?.use { input ->
                try {
                    BoundedInput.read(input, MAX_RESPONSE_BYTES) { job.ensureActive() }
                        .toString(Charsets.UTF_8)
                } catch (_: IllegalArgumentException) {
                    error("响应内容超过 4 MB 上限")
                }
            }.orEmpty()
            if (ResourceLinkTools.isAntiBotResponse(res.code, body)) {
                throw ResourceVerificationRequiredException(
                    siteName = siteName,
                    verifyUrl = url,
                    message = ResourceLinkTools.ANTI_BOT_MESSAGE,
                )
            }
            if (ResourceLinkTools.isGeoBlockedResponse(body)) {
                error(ResourceLinkTools.GEO_BLOCKED_MESSAGE)
            }
            if (ExtSourcePluginEngine.isHtmlLoginRedirectScript(body) ||
                ExtSourcePluginEngine.isStandaloneLoginPage(body, res.request.url.toString())
            ) {
                throw ExtLoginRequiredException(
                    loginUrl = plugin?.webBaseUrl?.ifBlank { baseUrl } ?: baseUrl.ifBlank { url },
                    message = "请先登录后查看该内容",
                )
            }
            if (res.code == 429 || ResourceLinkTools.isRateLimitedResponse(body)) {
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
            val tags = JSONArray()
            item.tags.forEach { tags.put(it) }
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
                    .put("isLatest", item.isLatest)
                    .put("tags", tags)
                    .put("isHd", item.isHd)
                    .put("is4k", item.is4k)
                    .put("hasMagnet", item.hasMagnet)
                    .put("isLtx", item.isLtx),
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
                val tagsArr = obj.optJSONArray("tags")
                val tags = buildList {
                    if (tagsArr != null) {
                        for (j in 0 until tagsArr.length()) {
                            val t = tagsArr.optString(j).trim()
                            if (t.isNotEmpty()) add(t)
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
                        tags = tags,
                        isHd = obj.optBoolean("isHd", false),
                        is4k = obj.optBoolean("is4k", false),
                        hasMagnet = obj.optBoolean("hasMagnet", false),
                        isLtx = obj.optBoolean("isLtx", false),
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

    private const val MAX_FOLLOWED_ACTORS = 200

    fun loadFollowedActors(): List<ExtCatalogActor> {
        val raw = ResourceSourcePrefs.loadExtCatalogFollowedActorsJson()
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                if (name.isEmpty()) continue
                add(
                    ExtCatalogActor(
                        name = name,
                        avatarUrl = obj.optString("avatarUrl"),
                        profileUrl = obj.optString("profileUrl"),
                    ),
                )
            }
        }
    }

    fun isActorFollowed(actor: ExtCatalogActor): Boolean {
        val key = actor.storageKey
        return loadFollowedActors().any { it.storageKey == key }
    }

    fun toggleFollowActor(actor: ExtCatalogActor): Boolean {
        val key = actor.storageKey
        val current = loadFollowedActors()
        val exists = current.any { it.storageKey == key }
        val next = if (exists) {
            current.filterNot { it.storageKey == key }
        } else {
            (listOf(actor) + current).take(MAX_FOLLOWED_ACTORS)
        }
        val arr = JSONArray()
        next.forEach { a ->
            arr.put(
                JSONObject()
                    .put("name", a.name)
                    .put("avatarUrl", a.avatarUrl)
                    .put("profileUrl", a.profileUrl),
            )
        }
        ResourceSourcePrefs.saveExtCatalogFollowedActorsJson(arr.toString())
        return !exists
    }

    private const val MAX_FOLLOWED_COLLECTIONS = 200
    private const val MAX_SEARCH_HISTORY = 20

    fun loadSearchHistory(): List<String> {
        val raw = ResourceSourcePrefs.loadExtSearchHistoryJson()
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val kw = arr.optString(i, "").trim()
                if (kw.isNotEmpty() && kw !in this) add(kw)
            }
        }
    }

    fun addSearchHistory(query: String) {
        val clean = query.trim().take(60)
        if (clean.isEmpty()) return
        val next = (listOf(clean) + loadSearchHistory().filterNot { it.equals(clean, ignoreCase = true) })
            .take(MAX_SEARCH_HISTORY)
        saveSearchHistoryList(next)
    }

    fun removeSearchHistory(query: String) {
        val clean = query.trim()
        saveSearchHistoryList(loadSearchHistory().filterNot { it.equals(clean, ignoreCase = true) })
    }

    fun clearSearchHistory() {
        saveSearchHistoryList(emptyList())
    }

    private fun saveSearchHistoryList(list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        ResourceSourcePrefs.saveExtSearchHistoryJson(arr.toString())
    }

    fun loadFollowedCollections(): List<ExtCatalogCollection> {
        val raw = ResourceSourcePrefs.loadExtCatalogFollowedCollectionsJson()
        if (raw.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name").trim()
                val kind = obj.optString("kindLabel").trim().ifBlank { "分类" }
                if (name.isEmpty()) continue
                add(ExtCatalogCollection(kindLabel = kind, name = name, url = obj.optString("url")))
            }
        }
    }

    fun isCollectionFollowed(collection: ExtCatalogCollection): Boolean {
        val key = collection.storageKey
        return loadFollowedCollections().any { it.storageKey == key }
    }

    fun toggleFollowCollection(collection: ExtCatalogCollection): Boolean {
        val key = collection.storageKey
        val current = loadFollowedCollections()
        val exists = current.any { it.storageKey == key }
        val next = if (exists) {
            current.filterNot { it.storageKey == key }
        } else {
            (listOf(collection) + current).take(MAX_FOLLOWED_COLLECTIONS)
        }
        val arr = JSONArray()
        next.forEach { c ->
            arr.put(
                JSONObject()
                    .put("kindLabel", c.kindLabel)
                    .put("name", c.name)
                    .put("url", c.url),
            )
        }
        ResourceSourcePrefs.saveExtCatalogFollowedCollectionsJson(arr.toString())
        return !exists
    }
}
