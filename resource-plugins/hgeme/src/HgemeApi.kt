package com.cloud123.app.data

import android.webkit.CookieManager
import com.cloud123.app.AppGraph
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.CancellableHttp
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit

/** 挂了站点（hgeme / xn--ykq321c.com 及其镜像节点）需要在应用内网页登录，原生接口复用 WebView 的会话 Cookie。 */
class HgemeAuthRequiredException(message: String) : Exception(message)

data class HgemeBanner(
    val id: String,
    val dir: String,
    val title: String,
    val name: String = "",
    val summary: String = "",
    val region: String = "",
    val category: String = "",
    val genres: List<String> = emptyList(),
    val coverUrl: String = "",
    val backdropUrl: String = "",
)

data class HgemeItem(
    val id: String,
    val dir: String,
    val title: String,
    val year: String = "",
    val metaText: String = "",
    val scoreText: String = "",
    val statusText: String = "",
    val qualityTags: List<String> = emptyList(),
    val magnetCount: Int = 0,
    val panCount: Int = 0,
    val playCount: Int = 0,
    val coverUrl: String = "",
    val backdropUrl: String = "",
    val summary: String = "",
)

data class HgemeSectionData(
    val title: String,
    val dir: String,
    val items: List<HgemeItem>,
)

data class HgemeHome(
    val nickname: String,
    val banners: List<HgemeBanner>,
    val sections: List<HgemeSectionData>,
)

data class HgemeListPage(
    val dir: String,
    val items: List<HgemeItem>,
    val page: Int,
    val totalPages: Int,
)

data class HgemeDetail(
    val id: String,
    val dir: String,
    val title: String,
    val name: String = "",
    val year: String = "",
    val dname: String = "",
    val statusText: String = "",
    val summary: String = "",
    val directors: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
    val actors: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val regions: List<String> = emptyList(),
    val languages: List<String> = emptyList(),
    val releaseDate: String = "",
    val duration: String = "",
    val doubanScore: String = "",
    val doubanVotes: String = "",
    val imdbScore: String = "",
    val imdbVotes: String = "",
    val tmdbId: String = "",
    val panTypes: List<String> = emptyList(),
    val coverUrl: String = "",
    val backdropUrl: String = "",
)

data class HgemeMagnet(
    val hash: String,
    val resourceId: String,
    val title: String,
    val sizeText: String = "",
    val timeText: String = "",
    val subtitleLabel: String = "",
    val qualityKey: String = "",
    val qualityLabel: String = "",
    val seeds: Int = 0,
    val peers: Int = 0,
    val completed: Int = 0,
    val isSpam: Boolean = false,
    val isFolder: Boolean = false,
)

data class HgemeQualityChoice(
    val key: String,
    val label: String,
    val count: Int,
)

data class HgemePan(
    val id: String,
    val title: String,
    val url: String,
    val password: String = "",
    val panName: String = "网盘",
    val user: String = "",
    val timeText: String = "",
    val isPending: Boolean = false,
)

data class HgemeDownloadData(
    val magnets: List<HgemeMagnet>,
    val qualityChoices: List<HgemeQualityChoice>,
    val pans: List<HgemePan>,
)

data class HgemePingResult(
    val latencyMs: Int? = null,
    val error: String? = null,
)

/** 节点测速排序：可用节点按延迟升序，测速中居次，失败节点放最后。 */
internal fun sortHgemeSpeedNodes(
    nodes: List<Pair<String, String>>,
    results: Map<String, HgemePingResult>,
): List<Pair<String, String>> = nodes.withIndex().sortedWith(
    compareBy<IndexedValue<Pair<String, String>>> { (_, pair) ->
        val res = results[pair.second]
        when {
            res?.latencyMs != null -> 0
            res == null -> 1
            else -> 2
        }
    }.thenBy { (_, pair) ->
        results[pair.second]?.latencyMs ?: Int.MAX_VALUE
    }.thenBy { it.index },
).map { it.value }

/** 挂了站点请求传输层返回体。 */
data class HgemeFetchResult(
    val statusCode: Int,
    val body: String,
)

/** 挂了站点分类列表排序选项（过滤掉在线播放排序项）。 */
data class HgemeFilterOption(
    val value: String,
    val label: String,
)

/** 在已登录会话中执行同源请求（例如复用可见 WebView 的 Cookie / UA / TLS 栈）；返回 null 时回退 OkHttp。 */
fun interface HgemeSessionFetcher {
    suspend fun fetch(url: String, referer: String, maxBytes: Int): HgemeFetchResult?
}

/**
 * 挂了站点原生接口：
 * - 优先复用应用内已保留 WebView 的同源 fetch 会话（共享 HttpOnly Cookie、真实 User-Agent 与浏览器网络栈），
 *   不可用时回退 OkHttp + flushed CookieManager + 真实 WebView User-Agent；
 * - 不破解、不绕过任何反爬/安全验证：需要登录或验证时抛出 [HgemeAuthRequiredException]，由界面引导到可见网页登录；
 * - 支持首页轮播+海报墙、电影/剧集/动漫列表、搜索、详情、磁力/网盘资源。
 */
object HgemeApi {
    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
    private const val IMG_HOST = "https://img.1234cdn.com"
    private const val MAX_PAGE_BYTES = 3 * 1024 * 1024
    private const val MAX_DOWNLOAD_BYTES = 6 * 1024 * 1024
    const val NAV_HOST = "xn--ykq321c.com"

    @Volatile
    var sessionFetcher: HgemeSessionFetcher? = null

    @Volatile
    private var runtimeUserAgent: String = ""

    fun setRuntimeUserAgent(userAgent: String?) {
        val clean = userAgent?.trim().orEmpty()
        if (clean.isNotEmpty()) runtimeUserAgent = clean
    }

    fun effectiveUserAgent(): String = runtimeUserAgent.ifBlank { BROWSER_UA }

    fun originOf(rawUrl: String): String {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return ""
        val scheme = uri.scheme?.lowercase(Locale.ROOT).orEmpty()
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        if ((scheme != "http" && scheme != "https") || host.isBlank()) return ""
        val defaultPort = if (scheme == "https") 443 else 80
        val portPart = if (uri.port > 0 && uri.port != defaultPort) ":${uri.port}" else ""
        return "$scheme://$host$portPart"
    }

    private val TAG_LABELS = listOf(
        "美国", "大陆", "日本", "剧情", "科幻", "动作", "喜剧", "爱情", "冒险", "犯罪",
        "悬疑", "儿童", "歌舞", "音乐", "奇幻", "动画", "恐怖", "惊悚", "丧尸", "战争",
        "传记", "纪录", "西部", "灾难", "古装", "武侠", "家庭", "短片", "校园", "文艺",
        "运动", "青春", "同性", "励志", "人性", "美食", "女性", "治愈", "历史", "真人秀",
        "脱口秀", "萌系", "日常", "热血", "机战", "游戏", "情色", "搞笑", "恋爱", "后宫",
        "百合", "基腐", "致郁", "异世界", "泡面", "战斗", "加拿大", "香港", "台湾", "韩国",
        "印度", "德国", "法国", "英国", "意大利", "巴西", "泰国", "澳大利亚", "荷兰", "西班牙", "墨西哥",
    )
    private val MOVIE_STATUS = listOf("预告", "高清", "标清", "低清", "抢先版")
    private val SUBTITLE_LABELS = listOf("", "简体", "繁体", "简繁", "中文")
    private val TYPE_ORDER = listOf("mv", "tv", "ac")

    val SORT_OPTIONS: List<HgemeFilterOption> = listOf(
        HgemeFilterOption("", "默认"),
        HgemeFilterOption("uptime", "更新时间"),
        HgemeFilterOption("date", "上映时间"),
        HgemeFilterOption("score", "评分最高"),
        HgemeFilterOption("number", "评分人数"),
        HgemeFilterOption("numbers", "评分总人数"),
        HgemeFilterOption("cscore", "综合评分"),
        HgemeFilterOption("bt", "磁力最多"),
        HgemeFilterOption("wp", "网盘最多"),
        HgemeFilterOption("rand", "随机"),
    )

    val RES_FILTER_OPTIONS: List<HgemeFilterOption> = listOf(
        HgemeFilterOption("", "全部资源"),
        HgemeFilterOption("磁力", "磁力"),
        HgemeFilterOption("网盘", "网盘"),
    )

    val QUALITY_OPTIONS: List<HgemeFilterOption> = listOf(
        HgemeFilterOption("", "全部画质"),
        HgemeFilterOption("4K", "4K"),
        HgemeFilterOption("1080P", "1080P"),
        HgemeFilterOption("720P", "720P"),
        HgemeFilterOption("8K", "8K"),
        HgemeFilterOption("3D", "3D"),
        HgemeFilterOption("BD", "BD"),
        HgemeFilterOption("HDR", "HDR"),
        HgemeFilterOption("DV", "DV"),
        HgemeFilterOption("原盘", "原盘"),
    )

    fun buildListUrl(
        baseUrl: String,
        dir: String,
        page: Int = 1,
        sort: String = "",
        res: String = "",
        quality: String = "",
    ): String {
        val base = normalizeBase(baseUrl)
        val d = normalizeDir(dir)
        val params = buildList {
            sort.trim().takeIf { it.isNotEmpty() }?.let { add("sort=${URLEncoder.encode(it, Charsets.UTF_8.name())}") }
            res.trim().takeIf { it.isNotEmpty() }?.let { add("res=${URLEncoder.encode(it, Charsets.UTF_8.name())}") }
            quality.trim().takeIf { it.isNotEmpty() }?.let { add("quality=${URLEncoder.encode(it, Charsets.UTF_8.name())}") }
            val safePage = page.coerceAtLeast(1)
            if (safePage > 1) add("page=$safePage")
        }
        return if (params.isEmpty()) "$base/$d" else "$base/$d?${params.joinToString("&")}"
    }

    fun normalizeBase(baseUrl: String): String {
        val clean = baseUrl.trim().trimEnd('/')
        val uri = runCatching { URI(clean) }.getOrNull()
        require(uri != null && (uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank()) {
            "观影站点域名必须以 http:// 或 https:// 开头"
        }
        return clean
    }

    fun isNavBase(baseUrl: String): Boolean {
        val host = runCatching { URI(normalizeBase(baseUrl)).host }.getOrNull().orEmpty()
        return host.equals(NAV_HOST, ignoreCase = true) || host.equals("www.$NAV_HOST", ignoreCase = true)
    }

    fun isContentBase(baseUrl: String): Boolean {
        val host = runCatching { URI(normalizeBase(baseUrl)).host }.getOrNull().orEmpty()
        return host.isNotBlank() && !isNavBase(baseUrl)
    }

    fun coverUrl(dir: String, id: String): String =
        if (dir.isBlank() || id.isBlank()) "" else "$IMG_HOST/img/$dir/$id/384.webp"

    fun backdropUrl(dir: String, id: String): String =
        if (dir.isBlank() || id.isBlank()) "" else "$IMG_HOST/img/${dir}/${id}_i/1100.webp"

    fun buildMagnet(hash: String, title: String = ""): String {
        val clean = hash.trim()
        if (clean.isEmpty()) return ""
        if (clean.startsWith("magnet:", ignoreCase = true)) return clean
        val base = "magnet:?xt=urn:btih:$clean"
        if (title.isBlank()) return base
        val encoded = runCatching { URLEncoder.encode(title, Charsets.UTF_8.name()).replace("+", "%20") }
            .getOrDefault(title)
        return "$base&dn=$encoded"
    }

    suspend fun fetchHome(baseUrl: String, client: OkHttpClient = AppGraph.http): HgemeHome =
        withContext(Dispatchers.IO) {
            val base = normalizeBase(baseUrl)
            val html = fetchText("$base/", client, MAX_PAGE_BYTES, referer = "$base/", cookieBase = base)
            parseHomeHtml(html, base)
        }

    suspend fun fetchList(
        baseUrl: String,
        dir: String,
        page: Int = 1,
        sort: String = "",
        res: String = "",
        quality: String = "",
        client: OkHttpClient = AppGraph.http,
    ): HgemeListPage = withContext(Dispatchers.IO) {
        val base = normalizeBase(baseUrl)
        val d = normalizeDir(dir)
        val safePage = page.coerceAtLeast(1)
        val url = buildListUrl(base, d, page = safePage, sort = sort, res = res, quality = quality)
        val html = fetchText(url, client, MAX_PAGE_BYTES, referer = "$base/$d", cookieBase = base)
        parseListHtml(html, base, d)
    }

    suspend fun fetchMore(
        baseUrl: String,
        dir: String,
        page: Int,
        client: OkHttpClient = AppGraph.http,
    ): HgemeSectionData = withContext(Dispatchers.IO) {
        val base = normalizeBase(baseUrl)
        val d = normalizeDir(dir)
        val p = page.coerceAtLeast(2)
        val text = fetchText("$base/res/change/$d/$p", client, MAX_DOWNLOAD_BYTES, referer = "$base/$d", cookieBase = base)
        parseMoreJson(text, d)
    }

    suspend fun fetchSearch(
        baseUrl: String,
        query: String,
        type: String = "",
        client: OkHttpClient = AppGraph.http,
    ): List<HgemeItem> = withContext(Dispatchers.IO) {
        val base = normalizeBase(baseUrl)
        val q = query.trim()
        require(q.isNotEmpty()) { "请输入搜索关键词" }
        val encoded = URLEncoder.encode(q, Charsets.UTF_8.name())
        val typeParam = type.trim()
        val url = "$base/search?q=$encoded&type=$typeParam&mode=1"
        val html = fetchText(url, client, MAX_PAGE_BYTES, referer = "$base/", cookieBase = base)
        parseSearchHtml(html, base)
    }

    suspend fun fetchDetail(
        baseUrl: String,
        dir: String,
        id: String,
        client: OkHttpClient = AppGraph.http,
    ): HgemeDetail = withContext(Dispatchers.IO) {
        val base = normalizeBase(baseUrl)
        val d = normalizeDir(dir)
        val cleanId = id.trim()
        require(cleanId.isNotEmpty() && cleanId.matches(Regex("[A-Za-z0-9_-]+"))) { "无效的视频 ID" }
        val html = fetchText("$base/$d/$cleanId", client, MAX_PAGE_BYTES, referer = "$base/", cookieBase = base)
        parseDetailHtml(html, base, d, cleanId)
    }

    suspend fun fetchDownload(
        baseUrl: String,
        dir: String,
        id: String,
        client: OkHttpClient = AppGraph.http,
    ): HgemeDownloadData = withContext(Dispatchers.IO) {
        val base = normalizeBase(baseUrl)
        val d = normalizeDir(dir)
        val cleanId = id.trim()
        require(cleanId.isNotEmpty() && cleanId.matches(Regex("[A-Za-z0-9_-]+"))) { "无效的视频 ID" }
        val text = fetchText("$base/res/downurl/$d/$cleanId", client, MAX_DOWNLOAD_BYTES, referer = "$base/$d/$cleanId", cookieBase = base)
        parseDownloadJson(text)
    }

    suspend fun fetchMagnet(
        baseUrl: String,
        resourceId: String,
        client: OkHttpClient = AppGraph.http,
    ): String = withContext(Dispatchers.IO) {
        val base = normalizeBase(baseUrl)
        val id = resourceId.trim()
        require(id.isNotEmpty()) { "无效的磁力 ID" }
        val text = fetchText("$base/res/magnet/${URLEncoder.encode(id, Charsets.UTF_8.name())}", client, 64 * 1024, referer = "$base/", cookieBase = base)
        parseMagnetJson(text)
    }

    /** 站点测速：请求站点自带的 `/ping/?时间戳`（与站内节点测速同一入口），返回耗时毫秒。 */
    suspend fun ping(baseUrl: String, client: OkHttpClient = AppGraph.http): HgemePingResult =
        withContext(Dispatchers.IO) {
            val base = runCatching { normalizeBase(baseUrl) }.getOrNull()
                ?: return@withContext HgemePingResult(error = "地址无效")
            val probeClient = client.newBuilder()
                .callTimeout(9, TimeUnit.SECONDS)
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(9, TimeUnit.SECONDS)
                .build()
            val request = Request.Builder()
                .url("$base/ping/?${System.currentTimeMillis()}")
                .header("User-Agent", BROWSER_UA)
                .header("Cache-Control", "no-cache")
                .header("Pragma", "no-cache")
                .build()
            val started = System.nanoTime()
            try {
                CancellableHttp.use(probeClient.newCall(request)) { res, _ ->
                    res.body?.bytes()
                    val ms = ((System.nanoTime() - started) / 1_000_000L).toInt().coerceAtLeast(0)
                    if (res.isSuccessful) HgemePingResult(latencyMs = ms)
                    else HgemePingResult(error = "HTTP ${res.code}")
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (err: Exception) {
                HgemePingResult(error = if (err is SocketTimeoutException) "超时" else "无法访问")
            }
        }

    // ---------------------------------------------------------------- parsing

    internal fun parseHomeHtml(html: String, baseUrl: String): HgemeHome {
        val header = extractHeaderOrNull(html)
            ?: throw ApiException("观影站点页面结构异常（缺少登录信息）")
        val bannerObj = extractObjRaw(html, "banner")?.let { runCatching { JSONObject(it) }.getOrNull() }
        val inlistRaw = extractRaw(html, "inlist")?.trim()?.let { raw ->
            when {
                raw.startsWith("[") -> runCatching { JSONArray(raw) }.getOrNull()
                raw.startsWith("{") -> runCatching { JSONObject(raw) }.getOrNull()
                else -> null
            }
        }
        val home = parseHomeObjects(header, bannerObj, inlistRaw)
        if (!hasLoggedInUser(header) && home.banners.isEmpty() && home.sections.isEmpty()) {
            throw HgemeAuthRequiredException("请先在网页中登录观影站点账号")
        }
        return home
    }

    /** 直接解析 WebView 内存中 `window._obj`（或词法作用域 `_obj`）序列化出的 JSON 快照。 */
    internal fun parseLiveHomeSnapshotJson(snapshotJson: String): HgemeHome {
        val root = runCatching { JSONObject(snapshotJson) }.getOrNull()
            ?: throw ApiException("观影站点页面快照解析失败")
        val path = root.optString("path").lowercase(Locale.ROOT)
        if (path.startsWith("/user/login")) {
            throw HgemeAuthRequiredException("请先在网页中登录观影站点账号")
        }
        val header = root.optJSONObject("header")
            ?: throw ApiException("观影站点页面结构异常（缺少 header）")
        val bannerObj = root.optJSONObject("banner")
        val inlistRaw = root.opt("inlist")?.takeUnless { it === JSONObject.NULL }
        val home = parseHomeObjects(header, bannerObj, inlistRaw)
        if (!hasLoggedInUser(header) && home.banners.isEmpty() && home.sections.isEmpty()) {
            throw HgemeAuthRequiredException("请先在网页中登录观影站点账号")
        }
        return home
    }

    private fun parseHomeObjects(
        header: JSONObject,
        bannerObj: JSONObject?,
        inlistRaw: Any?,
    ): HgemeHome {
        val user = header.optJSONObject("u")
        val nickname = user?.optString("n")?.trim().orEmpty()
        val banners = mutableListOf<HgemeBanner>()
        if (bannerObj != null) {
            runCatching {
                val ids = bannerObj.optJSONArray("i")
                val dirs = bannerObj.optJSONArray("y")
                val titles = bannerObj.optJSONArray("t")
                val names = bannerObj.optJSONArray("n")
                val summaries = bannerObj.optJSONArray("j")
                val regions = bannerObj.optJSONArray("d")
                val cats = bannerObj.optJSONArray("c")
                val genres = bannerObj.optJSONArray("l")
                val count = ids?.length() ?: 0
                for (i in 0 until count) {
                    val id = strAt(ids, i)
                    val dir = strAt(dirs, i).ifBlank { "mv" }
                    val title = strAt(titles, i)
                    if (id.isBlank() || title.isBlank()) continue
                    val genreList = mutableListOf<String>()
                    val g = genres?.optJSONArray(i)
                    if (g != null) for (j in 0 until g.length()) strAt(g, j).takeIf { it.isNotBlank() }?.let { genreList += it }
                    banners += HgemeBanner(
                        id = id,
                        dir = dir,
                        title = title,
                        name = strAt(names, i),
                        summary = strAt(summaries, i),
                        region = strAt(regions, i),
                        category = strAt(cats, i),
                        genres = genreList,
                        coverUrl = coverUrl(dir, id),
                        backdropUrl = backdropUrl(dir, id),
                    )
                }
            }
        }
        val sections = mutableListOf<HgemeSectionData>()
        when (inlistRaw) {
            is JSONArray -> {
                for (i in 0 until inlistRaw.length()) {
                    val obj = inlistRaw.optJSONObject(i) ?: continue
                    sections += parseSectionObject(obj, "mv")
                }
            }
            is JSONObject -> {
                sections += parseSectionObject(inlistRaw, "mv")
            }
        }
        return HgemeHome(nickname = nickname, banners = banners, sections = sections.filter { it.items.isNotEmpty() })
    }

    internal fun parseListHtml(html: String, baseUrl: String, fallbackDir: String): HgemeListPage {
        val header = extractHeaderOrNull(html)
        val raw = extractRaw(html, "inlist")
        if (raw == null) {
            if (header == null || !hasLoggedInUser(header)) {
                throw HgemeAuthRequiredException("请先在网页中登录观影站点账号")
            }
            throw ApiException("观影站点列表数据缺失，可能站点已改版")
        }
        val obj = runCatching { JSONObject(raw) }.getOrNull()
            ?: throw ApiException("观影站点列表数据解析失败")
        val section = parseSectionObject(obj, fallbackDir)
        if (section.items.isEmpty() && (header == null || !hasLoggedInUser(header))) {
            throw HgemeAuthRequiredException("请先在网页中登录观影站点账号")
        }
        val pageObj = extractObjRaw(html, "page")?.let { runCatching { JSONObject(it) }.getOrNull() }
        val total = pageObj?.optInt("pages", 1)?.coerceAtLeast(1) ?: 1
        val curr = pageObj?.optInt("curr", 1)?.coerceAtLeast(1) ?: 1
        return HgemeListPage(
            dir = section.dir.ifBlank { fallbackDir },
            items = section.items,
            page = curr,
            totalPages = total,
        )
    }

    internal fun parseMoreJson(text: String, fallbackDir: String): HgemeSectionData {
        ensureNotChallenge(text)
        val obj = runCatching { JSONObject(text) }.getOrNull()
            ?: throw HgemeAuthRequiredException("观影站点登录状态失效，请重新在网页中登录")
        return parseSectionObject(obj, fallbackDir)
    }

    internal fun parseSearchHtml(html: String, baseUrl: String): List<HgemeItem> {
        val header = extractHeaderOrNull(html)
        val searchRaw = extractRaw(html, "search")
        if (searchRaw == null) {
            if (header == null || !hasLoggedInUser(header)) {
                throw HgemeAuthRequiredException("请先在网页中登录观影站点账号")
            }
            throw ApiException("观影站点搜索数据缺失")
        }
        val search = runCatching { JSONObject(searchRaw) }.getOrNull() ?: return emptyList()
        val l = search.optJSONObject("l") ?: return emptyList()
        val titles = l.optJSONArray("title")
        val names = l.optJSONArray("name")
        val enames = l.optJSONArray("ename")
        val years = l.optJSONArray("year")
        val dirs = l.optJSONArray("d")
        val ids = l.optJSONArray("i")
        val infos = l.optJSONArray("info")
        val pf = l.optJSONObject("pf")
        val dbScores = pf?.optJSONObject("db")?.optJSONArray("s")
        val imScores = pf?.optJSONObject("im")?.optJSONArray("s")
        val count = titles?.length() ?: ids?.length() ?: 0
        val out = mutableListOf<HgemeItem>()
        for (i in 0 until count) {
            val id = strAt(ids, i)
            val title = strAt(titles, i).ifBlank { strAt(names, i).ifBlank { strAt(enames, i) } }
            if (id.isBlank() || title.isBlank()) continue
            val dir = strAt(dirs, i).ifBlank { "mv" }
            val score = firstPositiveScore(doubleAt(dbScores, i), doubleAt(imScores, i))
            out += HgemeItem(
                id = id,
                dir = dir,
                title = title,
                year = strAt(years, i),
                metaText = strAt(infos, i),
                scoreText = formatScore(score),
                coverUrl = coverUrl(dir, id),
                backdropUrl = backdropUrl(dir, id),
            )
        }
        return out
    }

    internal fun parseDetailHtml(html: String, baseUrl: String, dir: String, id: String): HgemeDetail {
        val header = extractHeaderOrNull(html)
        val raw = extractRaw(html, "d")
        if (raw == null) {
            if (header == null || !hasLoggedInUser(header)) {
                throw HgemeAuthRequiredException("请先在网页中登录观影站点账号")
            }
            throw ApiException("观影站点详情数据缺失")
        }
        val d = runCatching { JSONObject(raw) }.getOrNull() ?: throw ApiException("观影站点详情解析失败")
        val pf = d.optJSONObject("pf")
        val db = pf?.optJSONObject("db")
        val im = pf?.optJSONObject("im")
        val itemDir = d.optString("dir").trim().ifBlank { dir }
        val itemId = d.optString("id").trim().ifBlank { id }
        val status = Jsoup.parse(d.optString("status").orEmpty()).text().trim()
        return HgemeDetail(
            id = itemId,
            dir = itemDir,
            title = d.optString("title").trim(),
            name = d.optString("name").trim(),
            year = anyString(d.opt("year")),
            dname = d.optString("dname").trim(),
            statusText = status,
            summary = d.optString("summary").trim(),
            directors = stringArray(d.optJSONArray("daoyan")),
            writers = stringArray(d.optJSONArray("bianju")),
            actors = stringArray(d.optJSONArray("zhuyan")),
            genres = stringArray(d.optJSONArray("leixing")),
            regions = stringArray(d.optJSONArray("diqu")),
            languages = stringArray(d.optJSONArray("yuyan")),
            releaseDate = d.optString("stime").trim(),
            duration = d.optString("times").trim(),
            doubanScore = db?.let { anyString(it.opt("s")) }.orEmpty(),
            doubanVotes = db?.let { anyString(it.opt("r")) }.orEmpty(),
            imdbScore = im?.let { anyString(it.opt("s")) }.orEmpty(),
            imdbVotes = im?.let { anyString(it.opt("r")) }.orEmpty(),
            tmdbId = d.optString("tmdb").trim(),
            panTypes = stringArray(d.optJSONArray("wp_pans")),
            coverUrl = coverUrl(itemDir, itemId),
            backdropUrl = backdropUrl(itemDir, itemId),
        )
    }

    internal fun parseDownloadJson(text: String): HgemeDownloadData {
        ensureNotChallenge(text)
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: throw HgemeAuthRequiredException("观影站点登录状态失效，请重新在网页中登录")
        val code = anyString(root.opt("code"))
        if (code.isNotBlank() && code != "200") {
            val msg = root.optString("msg").trim().ifBlank { "获取资源失败（code=$code）" }
            if (msg.contains("登录")) throw HgemeAuthRequiredException(msg)
            throw ApiException(msg)
        }
        val downlist = root.optJSONObject("downlist")
        val type = downlist?.optJSONObject("type")
        val typeLabels = stringArray(type?.optJSONArray("a"))
        val typeKeys = stringArray(type?.optJSONArray("b"))
        val labelByKey = typeLabels.indices.associate { idx -> (typeKeys.getOrNull(idx).orEmpty()) to typeLabels[idx] }
        val list = downlist?.optJSONObject("list")
        val hashes = list?.optJSONArray("m")
        val titles = list?.optJSONArray("t")
        val sizes = list?.optJSONArray("s")
        val times = list?.optJSONArray("n")
        val seeds = list?.optJSONArray("e")
        val peers = list?.optJSONArray("d")
        val completed = list?.optJSONArray("c")
        val subtitleIdx = list?.optJSONArray("z")
        val qualityKeys = list?.optJSONArray("p")
        val resIds = list?.optJSONArray("u")
        val spam = list?.optJSONArray("j")
        val kinds = list?.optJSONArray("k")
        val magnetCount = maxOf(hashes?.length() ?: 0, titles?.length() ?: 0)
        val magnets = mutableListOf<HgemeMagnet>()
        for (i in 0 until magnetCount) {
            val hash = strAt(hashes, i).trim()
            val resId = strAt(resIds, i).trim()
            val title = strAt(titles, i).trim()
            if (title.isBlank() && hash.isBlank() && resId.isBlank()) continue
            if (hash.isBlank() && resId.isBlank()) continue
            val qKey = strAt(qualityKeys, i).trim()
            val sizeRaw = strAt(sizes, i).trim()
            val subIdx = intAt(subtitleIdx, i)
            magnets += HgemeMagnet(
                hash = hash,
                resourceId = resId,
                title = title.ifBlank { "磁力资源 ${i + 1}" },
                sizeText = normalizeSize(sizeRaw),
                timeText = strAt(times, i).trim(),
                subtitleLabel = SUBTITLE_LABELS.getOrElse(subIdx) { "" },
                qualityKey = qKey,
                qualityLabel = labelByKey[qKey].orEmpty(),
                seeds = intAt(seeds, i),
                peers = intAt(peers, i),
                completed = intAt(completed, i),
                isSpam = strAt(spam, i).trim() == "1",
                isFolder = intAt(kinds, i) != 0,
            )
        }
        val qualityChoices = mutableListOf<HgemeQualityChoice>()
        if (typeLabels.isNotEmpty()) {
            val counts = magnets.groupingBy { it.qualityKey }.eachCount()
            typeLabels.forEachIndexed { idx, label ->
                val key = typeKeys.getOrNull(idx).orEmpty()
                if (key.isBlank()) return@forEachIndexed
                val cnt = counts[key] ?: 0
                if (cnt > 0) qualityChoices += HgemeQualityChoice(key = key, label = label, count = cnt)
            }
        }
        val panlist = root.optJSONObject("panlist")
        val panIds = panlist?.optJSONArray("id")
        val panNames = panlist?.optJSONArray("name")
        val panPwds = panlist?.optJSONArray("p")
        val panUrls = panlist?.optJSONArray("url")
        val panTypes = panlist?.optJSONArray("type")
        val panUsers = panlist?.optJSONArray("user")
        val panGids = panlist?.optJSONArray("gid")
        val panTimes = panlist?.optJSONArray("time")
        val panTname = stringArray(panlist?.optJSONArray("tname"))
        val panCount = maxOf(panIds?.length() ?: 0, panNames?.length() ?: 0)
        val pans = mutableListOf<HgemePan>()
        for (i in 0 until panCount) {
            val url = strAt(panUrls, i).trim()
            if (url.isBlank()) continue
            val gid = strAt(panGids, i).trim()
            if (gid == "6") continue
            val title = strAt(panNames, i).trim()
            if (title.isBlank()) continue
            val typeIdx = strAt(panTypes, i).trim().toIntOrNull() ?: -1
            val panName = panTname.getOrNull(typeIdx).orEmpty().ifBlank { "网盘" }
            pans += HgemePan(
                id = strAt(panIds, i).trim(),
                title = title,
                url = url,
                password = strAt(panPwds, i).trim(),
                panName = panName,
                user = strAt(panUsers, i).trim(),
                timeText = strAt(panTimes, i).trim(),
            )
        }
        return HgemeDownloadData(
            magnets = magnets,
            qualityChoices = qualityChoices,
            pans = pans,
        )
    }

    internal fun parseMagnetJson(text: String): String {
        ensureNotChallenge(text)
        val obj = runCatching { JSONObject(text) }.getOrNull()
            ?: throw HgemeAuthRequiredException("观影站点登录状态失效，请重新在网页中登录")
        val code = anyString(obj.opt("code"))
        if (code.isNotBlank() && code != "200") {
            val msg = obj.optString("msg").trim().ifBlank { "获取磁力失败" }
            if (msg.contains("登录")) throw HgemeAuthRequiredException(msg)
            throw ApiException(msg)
        }
        val magnet = obj.optString("magnet").trim()
        if (magnet.startsWith("magnet:", ignoreCase = true)) return magnet
        val hash = obj.optString("hash").trim()
        if (hash.isNotBlank()) return buildMagnet(hash)
        throw ApiException(obj.optString("msg").trim().ifBlank { "暂无可用的磁力链接" })
    }

    // ---------------------------------------------------------------- internals

    private fun parseSectionObject(obj: JSONObject, fallbackDir: String): HgemeSectionData {
        val titles = obj.optJSONArray("t")
        val ids = obj.optJSONArray("i")
        val count = minOf(titles?.length() ?: 0, ids?.length() ?: 0)
        val tyRaw = obj.opt("ty")
        val sectionType = when (tyRaw) {
            is String -> tyRaw.trim()
            is JSONArray -> {
                val first = tyRaw.opt(0)
                dirFromType(first).ifBlank { fallbackDir }
            }
            else -> fallbackDir
        }.ifBlank { fallbackDir }
        val gs = obj.optJSONArray("g")
        val metas = obj.optJSONArray("a")
        val douban = obj.optJSONArray("d")
        val imdb = obj.optJSONArray("im")
        val mal = obj.optJSONArray("my")
        val magnetCounts = obj.optJSONArray("b")
        val panCounts = obj.optJSONArray("w")
        val playCounts = obj.optJSONArray("z")
        val quality = obj.optJSONArray("q")
        val items = mutableListOf<HgemeItem>()
        for (idx in 0 until count) {
            val title = strAt(titles, idx).trim()
            val id = strAt(ids, idx).trim()
            if (title.isBlank() || id.isBlank()) continue
            val itemDir = when (tyRaw) {
                is JSONArray -> dirFromType(tyRaw.opt(idx)).ifBlank { sectionType }
                else -> sectionType
            }
            val metaParts = mutableListOf<String>()
            val mArr = metas?.optJSONArray(idx)
            if (mArr != null) {
                for (j in 0 until mArr.length()) {
                    val v = mArr.opt(j)
                    if (j == 0) {
                        anyString(v).takeIf { it.isNotBlank() }?.let { metaParts += it }
                    } else {
                        val label = when (v) {
                            is Number -> TAG_LABELS.getOrNull(v.toInt())
                            is String -> v.takeIf { it.isNotBlank() }?.let { s -> s.toIntOrNull()?.let { TAG_LABELS.getOrNull(it) } ?: s }
                            else -> null
                        }
                        if (!label.isNullOrBlank()) metaParts += label
                    }
                }
            }
            val qualityTags = mutableListOf<String>()
            val qArr = quality?.optJSONArray(idx)
            if (qArr != null) for (j in 0 until qArr.length()) {
                strAt(qArr, j).trim().takeIf { it.isNotBlank() }?.let { qualityTags += it }
            }
            val score = firstPositiveScore(doubleAt(douban, idx), doubleAt(imdb, idx), doubleAt(mal, idx))
            val status = statusTextFor(gs?.opt(idx), itemDir)
            val year = metaParts.firstOrNull { it.matches(Regex("\\d{4}")) }.orEmpty()
            val metaText = if (metaParts.isNotEmpty()) metaParts.joinToString(" / ") else ""
            items += HgemeItem(
                id = id,
                dir = itemDir,
                title = title,
                year = year,
                metaText = metaText,
                scoreText = formatScore(score),
                statusText = status,
                qualityTags = qualityTags,
                magnetCount = intAt(magnetCounts, idx),
                panCount = intAt(panCounts, idx),
                playCount = intAt(playCounts, idx),
                coverUrl = coverUrl(itemDir, id),
                backdropUrl = backdropUrl(itemDir, id),
            )
        }
        val title = obj.optString("ht").trim().ifBlank {
            when (sectionType) {
                "mv" -> "电影"
                "tv" -> "剧集"
                "ac" -> "动漫"
                else -> "推荐"
            }
        }
        return HgemeSectionData(title = title, dir = sectionType, items = items)
    }

    internal fun ensureNotChallenge(text: String) {
        val head = text.take(5000)
        val lower = head.lowercase(Locale.ROOT)
        val hasLoggedInHeader = "_obj.header" in text && ("\"u\":{" in text || "\"u\": {" in text)
        val isPowPage = "<title>浏览器安全验证</title>" in head ||
            "window.powchallengeid" in lower ||
            "powsolve" in lower ||
            ("pow.core" in lower && "verify-card" in lower) ||
            ("浏览器安全验证" in head.take(1500) && "verify-card" in lower)
        if (isPowPage && !hasLoggedInHeader) {
            throw HgemeAuthRequiredException("需要登录观影站点并完成浏览器验证：请先在网页登录")
        }
    }

    private fun hasLoggedInUser(header: JSONObject): Boolean {
        val u = header.opt("u")
        if (u == null || u === JSONObject.NULL) return false
        if (u is JSONObject) return u.length() > 0
        if (u is String) return u.isNotBlank()
        return true
    }

    private fun extractHeaderOrNull(html: String): JSONObject? {
        ensureNotChallenge(html)
        return extractObjRaw(html, "header")?.let { runCatching { JSONObject(it) }.getOrNull() }
    }

    private fun statusTextFor(raw: Any?, dir: String): String {
        if (raw == null || raw == JSONObject.NULL) return ""
        if (raw is String) {
            val s = raw.trim()
            if (s.isNotEmpty()) return s
        }
        val num = when (raw) {
            is Number -> raw.toInt()
            is String -> raw.toIntOrNull() ?: return raw.trim()
            else -> return ""
        }
        return if (dir == "mv") {
            MOVIE_STATUS.getOrNull(num)?.let { if (num == 0) "预告" else it }.orEmpty()
        } else {
            when {
                num == 0 -> "预告"
                num < 0 -> "更至${-num}集"
                else -> "${num}集全"
            }
        }
    }

    private fun normalizeSize(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return ""
        return if (s.endsWith("B", ignoreCase = true)) s else "${s}B"
    }

    private fun normalizeDir(dir: String): String {
        val d = dir.trim().lowercase(Locale.ROOT)
        require(d == "mv" || d == "tv" || d == "ac") { "不支持的观影内容分类：$dir" }
        return d
    }

    private fun dirFromType(v: Any?): String = when (v) {
        is Number -> TYPE_ORDER.getOrNull(v.toInt() - 1).orEmpty()
        is String -> v.trim().takeIf { it in TYPE_ORDER }.orEmpty()
        else -> ""
    }

    private fun extractRaw(html: String, key: String): String? {
        val regex = Regex("_obj\\.${Regex.escape(key)}\\s*=\\s*")
        val match = regex.find(html) ?: return null
        var i = match.range.last + 1
        while (i < html.length && html[i].isWhitespace()) i++
        if (i >= html.length) return null
        val open = html[i]
        if (open != '{' && open != '[') return null
        val close = if (open == '{') '}' else ']'
        var depth = 0
        var inString = false
        var escaped = false
        for (j in i until html.length) {
            val c = html[j]
            if (inString) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') inString = false
            } else {
                when (c) {
                    '"' -> inString = true
                    open -> depth++
                    close -> {
                        depth--
                        if (depth == 0) return html.substring(i, j + 1)
                    }
                }
            }
        }
        return null
    }

    private fun extractObjRaw(html: String, key: String): String? = extractRaw(html, key)

    private fun stringArray(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val s = anyString(arr.opt(i)).trim()
            if (s.isNotEmpty()) out += s
        }
        return out
    }

    private fun strAt(arr: JSONArray?, idx: Int): String {
        if (arr == null || idx < 0 || idx >= arr.length()) return ""
        return anyString(arr.opt(idx))
    }

    private fun intAt(arr: JSONArray?, idx: Int): Int {
        if (arr == null || idx < 0 || idx >= arr.length()) return 0
        return when (val v = arr.opt(idx)) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull() ?: 0
            else -> 0
        }
    }

    private fun doubleAt(arr: JSONArray?, idx: Int): Double {
        if (arr == null || idx < 0 || idx >= arr.length()) return 0.0
        return when (val v = arr.opt(idx)) {
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull() ?: 0.0
            else -> 0.0
        }
    }

    private fun anyString(v: Any?): String = when (v) {
        null, JSONObject.NULL -> ""
        is String -> v
        else -> v.toString()
    }

    private fun firstPositiveScore(vararg scores: Double): Double = scores.firstOrNull { it > 0.0 } ?: 0.0

    private fun formatScore(score: Double): String {
        if (score <= 0.0) return ""
        return if (score % 1.0 == 0.0) score.toInt().toString()
        else String.format(Locale.US, "%.1f", score)
    }

    private suspend fun readCookie(baseUrl: String): String = withContext(Dispatchers.Main.immediate) {
        runCatching {
            val cm = CookieManager.getInstance()
            cm.flush()
            cm.getCookie(baseUrl)
        }.getOrNull().orEmpty()
    }

    private suspend fun fetchText(
        url: String,
        client: OkHttpClient,
        maxBytes: Int,
        referer: String = "",
        cookieBase: String = url,
    ): String {
        val bridge = sessionFetcher
        if (bridge != null && client === AppGraph.http) {
            val bridged = bridge.fetch(url = url, referer = referer, maxBytes = maxBytes)
            if (bridged != null) {
                if (bridged.statusCode !in 200..299) {
                    ensureNotChallenge(bridged.body)
                    if (bridged.statusCode == 401) {
                        throw HgemeAuthRequiredException("观影站点登录状态失效，请先在网页登录")
                    }
                    throw ApiException("观影站点请求失败（HTTP ${bridged.statusCode}）", bridged.statusCode)
                }
                return bridged.body
            }
        }
        val cookie = readCookie(cookieBase)
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", effectiveUserAgent())
            .header("Accept", "text/html,application/xhtml+xml,application/json;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        if (cookie.isNotBlank()) builder.header("Cookie", cookie)
        if (referer.isNotBlank()) builder.header("Referer", referer)
        return CancellableHttp.use(client.newCall(builder.build())) { res, _ ->
            val stream = res.body?.byteStream() ?: throw ApiException("观影站点返回空内容")
            val bytes = BoundedInput.read(stream, maxBytes.toLong())
            val body = bytes.toString(Charsets.UTF_8)
            if (!res.isSuccessful) {
                ensureNotChallenge(body)
                if (res.code == 401) {
                    throw HgemeAuthRequiredException("观影站点登录状态失效，请先在网页登录")
                }
                throw ApiException("观影站点请求失败（HTTP ${res.code}）", res.code)
            }
            body
        }
    }
}
