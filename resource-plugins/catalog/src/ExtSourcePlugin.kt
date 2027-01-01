package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.ResourceSourcePrefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale

/**
 * 声明式数据源插件模型（schemaVersion = 1，纯 JSON 配置，不执行任意脚本）。
 * 公开仓库不内置任何站点域名、私有接口路径或签名常量；均由用户自行导入。
 */
data class ExtSourcePlugin(
    val schemaVersion: Int,
    val id: String,
    val name: String,
    val version: String,
    val description: String,
    val baseUrl: String,
    val fallbackBaseUrls: List<String>,
    val webBaseUrl: String,
    val mode: ExtPluginMode,
    val headers: Map<String, String>,
    val signature: ExtPluginSignature,
    val image: ExtPluginImageConfig,
    val sections: List<ExtPluginOption>,
    val rankingPeriods: List<ExtPluginOption>,
    val endpoints: ExtPluginEndpoints,
    val fields: ExtPluginFields,
    val rawJson: String,
) {
    val allBaseUrls: List<String>
        get() = (listOf(baseUrl) + fallbackBaseUrls).map { it.trim().trimEnd('/') }.filter { it.isNotEmpty() }.distinct()

    val summaryText: String
        get() = buildString {
            append(name)
            if (version.isNotBlank()) append(" v$version")
            append(" · ")
            append(if (mode == ExtPluginMode.JSON) "JSON 接口" else "HTML 规则")
        }

    val endpointCoverageLabel: String
        get() = buildList {
            if (endpoints.latest != null) add("推荐")
            if (endpoints.rankings != null) add("排行")
            if (endpoints.search != null) add("搜索")
            if (endpoints.detail != null) add("详情")
            if (endpoints.magnets != null) add("磁力")
            if (endpoints.actor != null || endpoints.actors != null || endpoints.actorsCategory != null) add("演员")
            if (endpoints.collection != null) add("专题")
            if (endpoints.reviews != null) add("评论")
        }.joinToString(" / ").ifEmpty { "未配置端点" }
}

enum class ExtPluginMode(val id: String) {
    JSON("json"),
    HTML("html"),
}

data class ExtPluginOption(
    val label: String,
    val value: String,
)

data class ExtPluginSignature(
    val type: String = "none",
    val header: String = "",
    val value: String = "",
    val middle: String = "",
    val salt: String = "",
)

data class ExtPluginImageConfig(
    val mirrorPrefix: String = "",
    val baseUrl: String = "",
    val xorDecode: Boolean = false,
    val pathReplacements: Map<String, String> = emptyMap(),
)

/** HTML/JSON 插件请求遇到需要站点账号登录的页面时抛出（UI 保留骨架并提供「网页登录」入口）。 */
class ExtLoginRequiredException(
    val loginUrl: String,
    message: String = "该分区或内容需要登录站点账号后查看",
) : IOException(message)

data class ExtPluginEndpoint(
    val path: String,
    val itemsPath: String = "",
    val rootPath: String = "",
    val hasNextPath: String = "",
    val pageSize: Int = 24,
    val defaults: Map<String, String> = emptyMap(),
    val filterMap: Map<String, String> = emptyMap(),
    val sortMap: Map<String, String> = emptyMap(),
    val tagMap: Map<String, String> = emptyMap(),
    val durationMap: Map<String, String> = emptyMap(),
    val tagGroups: Map<String, Map<String, String>> = emptyMap(),
)

data class ExtPluginEndpoints(
    val latest: ExtPluginEndpoint? = null,
    val rankings: ExtPluginEndpoint? = null,
    val search: ExtPluginEndpoint? = null,
    val detail: ExtPluginEndpoint? = null,
    val magnets: ExtPluginEndpoint? = null,
    val reviews: ExtPluginEndpoint? = null,
    val actor: ExtPluginEndpoint? = null,
    val actors: ExtPluginEndpoint? = null,
    val actorsCategory: ExtPluginEndpoint? = null,
    val collection: ExtPluginEndpoint? = null,
    val actorSearch: ExtPluginEndpoint? = null,
    val actorRanking: ExtPluginEndpoint? = null,
    val topRanking: ExtPluginEndpoint? = null,
)

data class ExtPluginFields(
    val id: List<String> = listOf("id", "movie_id", "code"),
    val code: List<String> = listOf("number", "code", "serial"),
    val title: List<String> = listOf("title", "name"),
    val date: List<String> = listOf("release_date", "date", "published_at", "release_year", "year"),
    val coverUrl: List<String> = listOf("thumb_url", "cover_url", "cover", "poster"),
    val sampleUrls: List<String> = listOf("preview_images", "samples", "screenshots"),
    val rating: List<String> = listOf("score", "rating"),
    val ratingCount: List<String> = listOf("reviews_count", "rating_count", "score_count", "comments_count"),
    val hasSub: List<String> = listOf("has_cnsub", "has_sub", "subtitle"),
    val hasMagnet: List<String> = listOf("has_magnet", "has_download", "magnet_count"),
    val isHd: List<String> = listOf("is_hd", "hd"),
    val is4k: List<String> = listOf("is_4k", "uhd"),
    val isLtx: List<String> = listOf("is_ltx", "ltx", "crack_model", "crackModel"),
    val category: List<String> = listOf("type", "category"),
    val detailUrl: List<String> = listOf("url", "detail_url"),
    val tags: List<String> = listOf("tags", "genres"),
    val playable: List<String> = listOf("can_play", "playable", "is_playable", "canPlay"),
    val solo: List<String> = listOf("is_single", "is_solo", "solo", "is_single_actor"),
    val hasTrailer: List<String> = listOf("has_preview_video", "has_trailer", "preview_video_url", "trailer_url"),
    val hasPictures: List<String> = listOf("has_preview_images", "has_preview_image", "preview_images_count"),
    val description: List<String> = listOf("summary", "description", "plot"),
    val duration: List<String> = listOf("duration_minutes", "duration", "runtime", "length_minutes"),
    val maker: List<String> = listOf("maker", "studio"),
    val director: List<String> = listOf("director"),
    val publisher: List<String> = listOf("publisher", "label"),
    val series: List<String> = listOf("series"),
    val actors: List<String> = listOf("actors"),
    val actorId: List<String> = listOf("id", "actor_id"),
    val actorName: List<String> = listOf("name", "title"),
    val actorAvatar: List<String> = listOf("avatar_url", "avatar"),
    val actorUrl: List<String> = listOf("url", "profile_url"),
    val magnetTitle: List<String> = listOf("name", "title"),
    val magnetUrl: List<String> = listOf("link", "magnet", "url"),
    val magnetSize: List<String> = listOf("size_label", "size"),
    val magnetDate: List<String> = listOf("time", "date", "updated_at"),
    val magnetHd: List<String> = listOf("hd", "is_hd"),
    val magnetSub: List<String> = listOf("cnsub", "has_sub"),
    val magnetLtx: List<String> = listOf("is_ltx", "ltx", "crack_model", "crackModel"),
    val reviewAuthor: List<String> = listOf("username", "author", "user.name"),
    val reviewContent: List<String> = listOf("content", "text", "body"),
    val reviewScore: List<String> = listOf("score", "rating"),
    val reviewDate: List<String> = listOf("created_at", "date"),
    val reviewLikes: List<String> = listOf("likes_count", "likes"),
    val actorItems: List<String> = listOf("actor_movies", "actor_items", "also_starred", "same_actor_movies"),
    val relatedItems: List<String> = listOf("relative_movies", "related_movies", "related_items", "similar_movies", "recommendations"),
)

object ExtSourcePluginEngine {
    const val MAX_PLUGIN_BYTES = 256 * 1024
    private const val MAX_RESPONSE_BYTES = 4L * 1024 * 1024
    private const val SECTION_URL_MARKER = "/__ext_plugin__/section/"
    private const val ITEM_URL_MARKER = "/__ext_plugin__/item/"
    private const val ACTOR_URL_MARKER = "/__ext_plugin__/actor/"
    private const val COLLECTION_URL_MARKER = "/__ext_plugin__/collection/"
    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private const val MOBILE_BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val SUPPORTED_SIG_TYPES = setOf("none", "static_header", "timestamp_md5_dot")
    private val PLACEHOLDER_REGEX = Regex("\\{([A-Za-z0-9_]+)\\}")
    private val MAGNET_SCHEME_REGEX = Regex("^magnet:\\?.*", RegexOption.IGNORE_CASE)
    private val INFO_HASH_REGEX = Regex("^[A-Fa-f0-9]{40}$|^[A-Za-z2-7]{32}$")

    /** 空白通用插件模板（仅含 example.test 占位符，不含任何真实站点域名或密钥）。 */
    val TEMPLATE_JSON: String = """
{
  "schemaVersion": 1,
  "id": "my-custom-source",
  "name": "自定义片库源",
  "version": "1.0.0",
  "description": "填写你自己的接口域名与字段映射（支持 json 或 html 模式）",
  "baseUrl": "https://api.example.test",
  "fallbackBaseUrls": [],
  "webBaseUrl": "",
  "mode": "json",
  "headers": {
    "Accept": "application/json"
  },
  "signature": {
    "type": "none",
    "header": "",
    "middle": "",
    "salt": ""
  },
  "image": {
    "mirrorPrefix": "",
    "baseUrl": "",
    "xorDecode": false
  },
  "sections": [
    { "label": "全部", "value": "all" }
  ],
  "rankingPeriods": [
    { "label": "日榜", "value": "daily" },
    { "label": "周榜", "value": "weekly" },
    { "label": "月榜", "value": "monthly" }
  ],
  "endpoints": {
    "latest": {
      "path": "/api/latest?section={section}&filter={filter}&sort={sort}&page={page}&limit={limit}",
      "itemsPath": "data.items",
      "pageSize": 24,
      "defaults": { "section": "all", "filter": "all", "sort": "new", "limit": "24" }
    },
    "rankings": {
      "path": "/api/rankings?section={section}&period={period}&page={page}&limit={limit}",
      "itemsPath": "data.items",
      "pageSize": 50,
      "defaults": { "section": "all", "period": "daily", "limit": "50" }
    },
    "search": {
      "path": "/api/search?q={query}&page={page}&limit={limit}",
      "itemsPath": "data.items",
      "pageSize": 24,
      "defaults": { "limit": "24" }
    },
    "detail": {
      "path": "/api/detail/{id}",
      "rootPath": "data.item"
    },
    "magnets": {
      "path": "/api/detail/{id}/magnets",
      "itemsPath": "data.magnets"
    },
    "reviews": {
      "path": "/api/detail/{id}/reviews?page={page}&limit=20",
      "itemsPath": "data.reviews"
    }
  }
}
""".trimIndent()

    private var cache: Pair<String, ExtSourcePlugin>? = null
    @Synchronized private fun cachedPlugin(raw: String): ExtSourcePlugin =
        cache?.takeIf { it.first == raw }?.second ?: parse(raw).also { cache = raw to it }

    fun activeOrNull(): ExtSourcePlugin? = runCatching {
        if (!ResourceSourcePrefs.isExtPluginEnabled()) return null
        val raw = ResourceSourcePrefs.loadExtPluginJson()
        if (raw.isBlank()) return null
        cachedPlugin(raw)
    }.getOrNull()

    fun parse(rawJson: String): ExtSourcePlugin {
        val clean = rawJson.trim()
        require(clean.isNotEmpty()) { "插件配置不能为空" }
        require(clean.toByteArray(Charsets.UTF_8).size <= MAX_PLUGIN_BYTES) {
            "插件配置体积超过 ${MAX_PLUGIN_BYTES / 1024} KB 上限"
        }
        val root = runCatching { JSONObject(clean) }.getOrElse {
            throw IllegalArgumentException("插件 JSON 格式错误：${it.message}")
        }
        val schemaVersion = root.optInt("schemaVersion", 1)
        require(schemaVersion == 1) { "不支持的 schemaVersion：$schemaVersion（仅支持 1）" }

        val name = root.optString("name", "").trim().take(24)
        require(name.isNotEmpty()) { "插件缺少 name 字段" }

        val baseUrl = root.optString("baseUrl", "").trim().trimEnd('/')
        require(isHttpUrl(baseUrl)) { "插件 baseUrl 必须为有效的 http/https 地址" }

        val fallbackBaseUrls = readStringList(root.optJSONArray("fallbackBaseUrls"))
            .map { it.trimEnd('/') }
            .filter { isHttpUrl(it) && !it.equals(baseUrl, true) }

        val webBaseUrl = root.optString("webBaseUrl", "").trim().trimEnd('/')
            .takeIf { isHttpUrl(it) }.orEmpty()

        val modeRaw = root.optString("mode", "json").trim().lowercase(Locale.ROOT)
        val mode = when (modeRaw) {
            "json" -> ExtPluginMode.JSON
            "html" -> ExtPluginMode.HTML
            else -> throw IllegalArgumentException("不支持的 mode：$modeRaw（仅支持 json 或 html）")
        }

        val headers = readStringMap(root.optJSONObject("headers"))
        val sigObj = root.optJSONObject("signature")
        val sigType = sigObj?.optString("type", "none")?.trim()?.lowercase(Locale.ROOT).orEmpty().ifBlank { "none" }
        require(sigType in SUPPORTED_SIG_TYPES) { "不支持的 signature.type：$sigType" }
        val signature = ExtPluginSignature(
            type = sigType,
            header = sigObj?.optString("header", "")?.trim().orEmpty(),
            value = sigObj?.optString("value", "")?.trim().orEmpty(),
            middle = sigObj?.optString("middle", "")?.trim().orEmpty(),
            salt = sigObj?.optString("salt", "")?.trim().orEmpty(),
        )

        val imgObj = root.optJSONObject("image")
        val image = ExtPluginImageConfig(
            mirrorPrefix = imgObj?.optString("mirrorPrefix", "")?.trim()?.trimEnd('/')
                ?.takeIf { isHttpUrl(it) }.orEmpty(),
            baseUrl = imgObj?.optString("baseUrl", "")?.trim()?.trimEnd('/')
                ?.takeIf { isHttpUrl(it) }.orEmpty(),
            xorDecode = imgObj?.optBoolean("xorDecode", false) ?: false,
            pathReplacements = readStringMap(imgObj?.optJSONObject("pathReplacements")),
        )

        val sections = readOptionList(root.optJSONArray("sections"))
        val rankingPeriods = readOptionList(root.optJSONArray("rankingPeriods"))

        val epObj = root.optJSONObject("endpoints")
        val endpoints = ExtPluginEndpoints(
            latest = parseEndpoint(epObj?.optJSONObject("latest")),
            rankings = parseEndpoint(epObj?.optJSONObject("rankings")),
            search = parseEndpoint(epObj?.optJSONObject("search")),
            detail = parseEndpoint(epObj?.optJSONObject("detail")),
            magnets = parseEndpoint(epObj?.optJSONObject("magnets")),
            reviews = parseEndpoint(epObj?.optJSONObject("reviews")),
            actor = parseEndpoint(epObj?.optJSONObject("actor")),
            actors = parseEndpoint(epObj?.optJSONObject("actors")),
            actorsCategory = parseEndpoint(epObj?.optJSONObject("actorsCategory")),
            collection = parseEndpoint(epObj?.optJSONObject("collection")),
            actorSearch = parseEndpoint(epObj?.optJSONObject("actorSearch")),
            actorRanking = parseEndpoint(epObj?.optJSONObject("actorRanking")),
            topRanking = parseEndpoint(epObj?.optJSONObject("topRanking")),
        )
        require(
            endpoints.latest != null || endpoints.rankings != null || endpoints.search != null || endpoints.detail != null,
        ) { "插件 endpoints 至少需要配置 latest / rankings / search / detail 之一" }

        val fields = parseFields(root.optJSONObject("fields"))
        val id = root.optString("id", "").trim()
            .ifBlank { name.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9_-]"), "-") }
            .ifBlank { "ext-plugin" }
            .take(48)

        return ExtSourcePlugin(
            schemaVersion = schemaVersion,
            id = id,
            name = name,
            version = root.optString("version", "1.0.0").trim().take(24),
            description = root.optString("description", "").trim().take(160),
            baseUrl = baseUrl,
            fallbackBaseUrls = fallbackBaseUrls,
            webBaseUrl = webBaseUrl,
            mode = mode,
            headers = headers,
            signature = signature,
            image = image,
            sections = sections,
            rankingPeriods = rankingPeriods,
            endpoints = endpoints,
            fields = fields,
            rawJson = clean,
        )
    }

    suspend fun fetchPluginFromUrl(
        url: String,
        client: OkHttpClient = AppGraph.http,
    ): ExtSourcePlugin = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        require(isHttpUrl(cleanUrl)) { "订阅地址必须为有效的 http/https 链接" }
        val req = Request.Builder()
            .url(cleanUrl)
            .header("User-Agent", BROWSER_UA)
            .header("Accept", "application/json,text/plain,*/*")
            .build()
        val body = CancellableHttp.use(client.newCall(req)) { res, job ->
            if (!res.isSuccessful) error("拉取插件失败：HTTP ${res.code}")
            res.body?.byteStream()?.use { input ->
                try {
                    BoundedInput.read(input, MAX_PLUGIN_BYTES.toLong()) { job.ensureActive() }
                        .toString(Charsets.UTF_8)
                } catch (_: IllegalArgumentException) {
                    error("插件文件超过 ${MAX_PLUGIN_BYTES / 1024} KB 上限")
                }
            }.orEmpty()
        }
        parse(body)
    }

    fun isPluginSectionUrl(url: String): Boolean = url.contains(SECTION_URL_MARKER)

    fun extractSectionValue(url: String): String {
        val idx = url.indexOf(SECTION_URL_MARKER)
        if (idx < 0) return ""
        val raw = url.substring(idx + SECTION_URL_MARKER.length).substringBefore('?').substringBefore('#')
        return runCatching { java.net.URLDecoder.decode(raw, Charsets.UTF_8.name()) }.getOrDefault(raw)
    }

    fun buildSectionUrl(plugin: ExtSourcePlugin, value: String): String =
        "${plugin.baseUrl}$SECTION_URL_MARKER${encodeSegment(value)}"

    fun buildSectionLinks(plugin: ExtSourcePlugin): List<ExtCatalogSectionLink> =
        plugin.sections.map { ExtCatalogSectionLink(label = it.label, url = buildSectionUrl(plugin, it.value)) }

    fun resolvePeriodValue(plugin: ExtSourcePlugin, period: ExtCatalogPeriod): String {
        val byLabel = plugin.rankingPeriods.firstOrNull { it.label == period.label }?.value
        if (!byLabel.isNullOrBlank()) return byLabel
        val byOrdinal = plugin.rankingPeriods.getOrNull(period.ordinal)?.value
        if (!byOrdinal.isNullOrBlank()) return byOrdinal
        return period.param
    }

    fun resolvePeriodLabel(plugin: ExtSourcePlugin, period: ExtCatalogPeriod): String =
        plugin.rankingPeriods.getOrNull(period.ordinal)?.label?.takeIf { it.isNotBlank() } ?: period.label

    /** 供图片请求复用插件请求头与解码标记。 */
    fun extraRequestHeaders(plugin: ExtSourcePlugin, nowSeconds: Long = System.currentTimeMillis() / 1000L): Map<String, String> =
        buildMap {
            plugin.headers.forEach { (k, v) ->
                if (!k.equals("Host", true) && !k.equals("Content-Length", true)) {
                    put(k, v)
                }
            }
            val sig = plugin.signature
            when (sig.type) {
                "static_header" -> if (sig.header.isNotBlank() && sig.value.isNotBlank()) {
                    put(sig.header, sig.value)
                }
                "timestamp_md5_dot" -> if (sig.header.isNotBlank() && sig.middle.isNotBlank() && sig.salt.isNotBlank()) {
                    val digest = md5Hex("$nowSeconds${sig.salt}")
                    put(sig.header, "$nowSeconds.${sig.middle}.$digest")
                }
            }
        }

    internal fun buildEndpointPath(
        endpoint: ExtPluginEndpoint,
        vars: Map<String, String>,
    ): String {
        val merged = LinkedHashMap<String, String>(endpoint.defaults)
        vars.forEach { (k, v) ->
            if (v.isNotEmpty() || !merged.containsKey(k)) {
                merged[k] = v
            }
        }
        return PLACEHOLDER_REGEX.replace(endpoint.path) { match ->
            val key = match.groupValues[1]
            val raw = merged[key].orEmpty()
            encodeParam(raw)
        }
    }

    internal fun buildEndpointUrl(
        baseUrl: String,
        endpoint: ExtPluginEndpoint,
        vars: Map<String, String>,
    ): String {
        val cleanBase = baseUrl.trimEnd('/')
        val resolved = buildEndpointPath(endpoint, vars)
        return when {
            isHttpUrl(resolved) -> resolved
            resolved.startsWith("/") -> "$cleanBase$resolved"
            else -> "$cleanBase/$resolved"
        }
    }

    internal suspend fun loadTagDirectory(plugin: ExtSourcePlugin, path: String, client: OkHttpClient = AppGraph.http): PluginHttpResult =
        withContext(Dispatchers.IO) {
            val result = executeWithFallback(plugin, ExtPluginEndpoint(path), emptyMap(), client)
            if (plugin.mode == ExtPluginMode.JSON) ensureApiOk(JSONObject(result.body))
            result
        }

    suspend fun fetchList(
        plugin: ExtSourcePlugin,
        tab: ExtCatalogTab,
        sort: ExtCatalogSort,
        period: ExtCatalogPeriod,
        query: String,
        page: Int,
        sectionValue: String = "",
        filterKey: String = "",
        sortKey: String = "",
        client: OkHttpClient = AppGraph.http,
        searchScope: ExtSearchScope = ExtSearchScope.MOVIES,
        filterYear: String = "",
        filterMonth: String = "",
        filterTags: String = "",
        filterDuration: String = "",
        tagQuery: String? = null,
    ): ExtCatalogPage = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(1)
        val endpoint = when (tab) {
            ExtCatalogTab.RANKING -> plugin.endpoints.rankings
                ?: error("当前插件未配置 rankings（排行榜）端点")
            ExtCatalogTab.SEARCH -> plugin.endpoints.search
                ?: error("当前插件未配置 search（搜索）端点")
            else -> plugin.endpoints.latest
                ?: plugin.endpoints.rankings
                ?: error("当前插件未配置 latest（推荐/列表）端点")
        }
        val mappedSection = sectionValue.trim()
            .ifBlank { endpoint.defaults["section"].orEmpty() }
            .ifBlank { plugin.sections.firstOrNull()?.value.orEmpty() }
        val mappedFilter = mapValue(endpoint.filterMap, filterKey.trim(), endpoint.defaults["filter"].orEmpty())
        val rawSortKey = sortKey.trim().ifBlank { sort.param.ifBlank { "default" } }
        val mappedSort = mapValue(endpoint.sortMap, rawSortKey, sort.param.ifBlank { endpoint.defaults["sort"].orEmpty() })
        val mappedPeriod = resolvePeriodValue(plugin, period)
        val vars = buildMap {
            put("section", mappedSection)
            put("cat", mappedSection)
            put("filter", mappedFilter)
            put("year", filterYear)
            put("month", filterMonth)
            put("tags", filterTags)
            put("tagQuery", tagQuery.orEmpty())
            put("duration", filterDuration)
            put("sort", mappedSort)
            put("period", mappedPeriod)
            put("query", query.trim())
            put("q", query.trim())
            put("page", safePage.toString())
            put("limit", endpoint.defaults["limit"] ?: endpoint.pageSize.toString())
        }
        val request = if (tab == ExtCatalogTab.SEARCH && plugin.mode == ExtPluginMode.HTML) {
            endpoint.copy(path = catalogSearchPath(endpoint.path, searchScope, sort))
        } else endpoint
        val res = executeWithFallback(plugin, request, vars, client)
        if (tagQuery != null) {
            val expected = buildEndpointUrl(res.baseUrl, request, vars).toHttpUrl()
            val received = res.finalUrl.ifBlank { expected.toString() }.toHttpUrl()
            check(received.encodedPath.trimEnd('/') == expected.encodedPath.trimEnd('/') &&
                expected.queryParameterNames.filter { it.startsWith("c") || it == "filter_by" }.all { key ->
                    expected.queryParameter(key)?.split(',')?.sorted() == received.queryParameter(key)?.split(',')?.sorted()
                }) { "站源未保留筛选条件，请重新登录或刷新重试" }
            if (plugin.mode == ExtPluginMode.JSON) {
                val root = JSONObject(res.body)
                ensureApiOk(root)
                check(resolveArray(root, endpoint.itemsPath) != null) { "接口未返回筛选列表，请检查站源" }
            }
        }
        if (plugin.mode == ExtPluginMode.HTML) {
            val pageUrl = res.finalUrl.ifBlank { buildEndpointUrl(res.baseUrl, request, vars) }
            if (tab == ExtCatalogTab.SEARCH && searchScope.isDirectory) {
                return@withContext extractCatalogDirectories(res.body, pageUrl, searchScope, safePage)
            }
            val parsed = ExtCatalogService.parseListHtml(res.body, pageUrl, safePage, forPlugin = true)
            val normalizedItems = parsed.items.map { it.copy(coverUrl = ExtCatalogService.portraitCoverOf(it.coverUrl)) }
            val normalizedLatest = parsed.latestItems.map { it.copy(coverUrl = ExtCatalogService.portraitCoverOf(it.coverUrl)) }
            return@withContext parsed.copy(
                items = normalizedItems,
                latestItems = normalizedLatest,
                sectionLinks = buildSectionLinks(plugin).ifEmpty { parsed.sectionLinks },
            )
        }
        parseListJson(plugin, endpoint, res.body, res.baseUrl, safePage)
    }

    suspend fun fetchDetail(
        plugin: ExtSourcePlugin,
        item: ExtCatalogItem,
        client: OkHttpClient = AppGraph.http,
    ): ExtCatalogDetail = withContext(Dispatchers.IO) {
        val itemId = resolveDetailId(plugin, item)
        require(itemId.isNotEmpty()) { "该条目缺少有效 ID，无法请求插件详情" }
        val detailEp = plugin.endpoints.detail
            ?: error("当前插件未配置 detail（详情）端点")
        val vars = mapOf("id" to itemId, "code" to item.code)
        val res = executeWithFallback(plugin, detailEp, vars, client)
        if (plugin.mode == ExtPluginMode.HTML) {
            val pageUrl = res.finalUrl.ifBlank { buildEndpointUrl(res.baseUrl, detailEp, vars) }
            return@withContext ExtCatalogService.parseDetailHtml(res.body, item, pageUrl, forPlugin = true)
        }
        val baseDetail = parseDetailJson(plugin, detailEp, res.body, item, res.baseUrl)
        val magnets = plugin.endpoints.magnets?.let { magEp ->
            runCatching {
                val mRes = executeWithFallback(plugin, magEp, vars, client)
                parseMagnetsJson(plugin, magEp, mRes.body)
            }.getOrDefault(emptyList())
        }.orEmpty()
        val comments = plugin.endpoints.reviews?.let { revEp ->
            runCatching {
                val rRes = executeWithFallback(
                    plugin,
                    revEp,
                    vars + mapOf("page" to "1", "limit" to revEp.pageSize.toString()),
                    client,
                )
                parseReviewsJson(plugin, revEp, rRes.body)
            }.getOrDefault(emptyList())
        }.orEmpty()
        val finalMagnets = magnets.ifEmpty { baseDetail.magnets }
        baseDetail.copy(
            magnets = finalMagnets,
            comments = comments.ifEmpty { baseDetail.comments },
            item = baseDetail.item.copy(
                hasMagnet = baseDetail.item.hasMagnet || finalMagnets.isNotEmpty(),
                hasSub = baseDetail.item.hasSub || finalMagnets.any { it.hasSub },
                isHd = baseDetail.item.isHd || finalMagnets.any { it.isHd },
                isLtx = baseDetail.item.isLtx || finalMagnets.any { it.isLtx },
            ),
        )
    }

    internal suspend fun fetchTopicPage(
        plugin: ExtSourcePlugin, url: String, page: Int, client: OkHttpClient = AppGraph.http,
    ): ExtCatalogPage = withContext(Dispatchers.IO) {
        val origin = ExtCatalogService.originOf(url)
        require(plugin.mode == ExtPluginMode.HTML && origin.isNotEmpty() &&
            plugin.allBaseUrls.any { ExtCatalogService.originOf(it) == origin }) { "无效的标签页地址" }
        val target = ExtCatalogService.withPageParam(url, page)
        val res = executeRequestWithSession(plugin, target, client)
        val parsed = ExtCatalogService.parseListHtml(res.body, res.finalUrl.ifBlank { target }, page, forPlugin = true)
        parsed.copy(items = parsed.items.map { it.copy(coverUrl = ExtCatalogService.portraitCoverOf(it.coverUrl)) })
    }

    suspend fun fetchStills(
        plugin: ExtSourcePlugin,
        item: ExtCatalogItem,
        client: OkHttpClient = AppGraph.http,
    ): List<String> = fetchCardDetail(plugin, item, client).item.stillUrls

    // 筛选与预览都只需要详情本身，不额外请求评论或下载列表。
    internal suspend fun fetchCardDetail(
        plugin: ExtSourcePlugin, item: ExtCatalogItem, client: OkHttpClient = AppGraph.http,
    ): ExtCatalogDetail = withContext(Dispatchers.IO) {
        val itemId = resolveDetailId(plugin, item)
        if (itemId.isEmpty()) return@withContext ExtCatalogDetail(item)
        val detailEp = plugin.endpoints.detail ?: return@withContext ExtCatalogDetail(item)
        val vars = mapOf("id" to itemId, "code" to item.code)
        val res = executeWithFallback(plugin, detailEp, vars, client)
        if (plugin.mode == ExtPluginMode.HTML) {
            val pageUrl = res.finalUrl.ifBlank { buildEndpointUrl(res.baseUrl, detailEp, vars) }
            return@withContext ExtCatalogService.parseDetailHtml(res.body, item, pageUrl, forPlugin = true)
        }
        parseDetailJson(plugin, detailEp, res.body, item, res.baseUrl)
    }

    suspend fun fetchActorPage(
        plugin: ExtSourcePlugin,
        actor: ExtCatalogActor,
        page: Int,
        client: OkHttpClient = AppGraph.http,
    ): ExtCatalogActorPage = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(1)
        val actorEp = plugin.endpoints.actor
        if (actorEp == null) {
            val searchRes = fetchList(
                plugin = plugin,
                tab = ExtCatalogTab.SEARCH,
                sort = ExtCatalogSort.DEFAULT,
                period = ExtCatalogPeriod.WEEK,
                query = actor.name,
                page = safePage,
                client = client,
            )
            return@withContext ExtCatalogActorPage(
                actor = actor,
                pageUrl = searchRes.pageUrl,
                page = safePage,
                hasNext = searchRes.hasNext,
                items = searchRes.items,
            )
        }
        val actorId = extractMarkerId(actor.profileUrl, ACTOR_URL_MARKER)
            .ifBlank {
                if (actor.hasProfileUrl) actor.profileUrl.substringBefore('?').trimEnd('/').substringAfterLast('/')
                else ""
            }
            .ifBlank { actor.name }
        val vars = mapOf(
            "id" to actorId,
            "name" to actor.name,
            "query" to actor.name,
            "page" to safePage.toString(),
            "limit" to actorEp.defaults["limit"].orEmpty().ifBlank { actorEp.pageSize.toString() },
        )
        val directActorUrl = actor.profileUrl.trim().takeIf {
            plugin.mode == ExtPluginMode.HTML && isHttpUrl(it) && !it.contains(ACTOR_URL_MARKER)
        }
        val targetUrl = directActorUrl?.let { appendPageParamIfAbsent(it, safePage) }
        val res = executeDirectOrEndpoint(plugin, actorEp, vars, targetUrl, client)
        if (plugin.mode == ExtPluginMode.HTML) {
            val pageUrl = res.finalUrl.ifBlank { targetUrl ?: buildEndpointUrl(res.baseUrl, actorEp, vars) }
            return@withContext ExtCatalogService.parseActorPageHtml(res.body, actor, pageUrl, safePage, forPlugin = true)
        }
        val listPage = parseListJson(plugin, actorEp, res.body, res.baseUrl, safePage)
        ExtCatalogActorPage(
            actor = actor,
            pageUrl = listPage.pageUrl,
            page = safePage,
            hasNext = listPage.hasNext,
            items = listPage.items,
        )
    }

    suspend fun fetchCollectionPage(
        plugin: ExtSourcePlugin,
        collection: ExtCatalogCollection,
        page: Int,
        client: OkHttpClient = AppGraph.http,
    ): ExtCatalogCollectionPage = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(1)
        val colEp = plugin.endpoints.collection
        val directUrl = collection.url.trim().takeIf {
            plugin.mode == ExtPluginMode.HTML && isHttpUrl(it) && !it.contains(COLLECTION_URL_MARKER)
        }
        // 优先使用详情页解析出的真实实体链接（如标签 /tags?c=...、片商 /makers/...），无需强配 collection 端点
        if (colEp == null) {
            if (directUrl != null && plugin.mode == ExtPluginMode.HTML) {
                val pageUrl = appendPageParamIfAbsent(directUrl, safePage)
                val res = executeDirectOrEndpoint(plugin, fallbackHtmlListEndpoint(plugin), emptyMap(), pageUrl, client)
                return@withContext ExtCatalogService.parseCollectionPageHtml(
                    res.body,
                    collection,
                    res.finalUrl.ifBlank { pageUrl },
                    safePage,
                )
            }
            val searchRes = fetchList(
                plugin = plugin,
                tab = ExtCatalogTab.SEARCH,
                sort = ExtCatalogSort.DEFAULT,
                period = ExtCatalogPeriod.WEEK,
                query = collection.name,
                page = safePage,
                client = client,
            )
            return@withContext ExtCatalogCollectionPage(
                collection = collection,
                pageUrl = searchRes.pageUrl,
                page = safePage,
                hasNext = searchRes.hasNext,
                items = searchRes.items,
            )
        }
        val colId = extractMarkerId(collection.url, COLLECTION_URL_MARKER)
            .ifBlank {
                if (collection.hasUrl) collection.url.substringBefore('?').trimEnd('/').substringAfterLast('/')
                else ""
            }
            .ifBlank { collection.name }
        val vars = mapOf(
            "id" to colId,
            "kind" to collection.kindLabel,
            "name" to collection.name,
            "query" to collection.name,
            "filterBy" to colId,
            "page" to safePage.toString(),
            "limit" to colEp.defaults["limit"].orEmpty().ifBlank { colEp.pageSize.toString() },
        )
        val targetUrl = directUrl?.let { appendPageParamIfAbsent(it, safePage) }
        val res = executeDirectOrEndpoint(plugin, colEp, vars, targetUrl, client)
        if (plugin.mode == ExtPluginMode.HTML) {
            val pageUrl = res.finalUrl.ifBlank { targetUrl ?: buildEndpointUrl(res.baseUrl, colEp, vars) }
            return@withContext ExtCatalogService.parseCollectionPageHtml(res.body, collection, pageUrl, safePage, forPlugin = true)
        }
        val listPage = parseListJson(plugin, colEp, res.body, res.baseUrl, safePage)
        ExtCatalogCollectionPage(
            collection = collection,
            pageUrl = listPage.pageUrl,
            page = safePage,
            hasNext = listPage.hasNext,
            items = listPage.items,
        )
    }

    /** 演员搜索（HTML 模式优先走插件 actorSearch 端点，支持 {query} 占位；否则回退影片详情提取）。 */
    suspend fun searchActors(
        plugin: ExtSourcePlugin,
        query: String,
        page: Int = 1,
        client: OkHttpClient = AppGraph.http,
    ): List<ExtCatalogActor> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext emptyList()
        val ep = plugin.endpoints.actorSearch
        if (ep != null) {
            val vars = mapOf(
                "query" to clean,
                "q" to clean,
                "name" to clean,
                "page" to page.coerceAtLeast(1).toString(),
            )
            val res = executeWithFallback(plugin, ep, vars, client)
            if (plugin.mode == ExtPluginMode.HTML) {
                val pageUrl = res.finalUrl.ifBlank { buildEndpointUrl(res.baseUrl, ep, vars) }
                return@withContext ExtCatalogService.extractSearchActorsFromHtml(res.body, pageUrl)
            }
            val arr = resolveArray(JSONObject(res.body), ep.itemsPath) ?: return@withContext emptyList()
            val out = mutableListOf<ExtCatalogActor>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = readString(obj, plugin.fields.actorName).trim()
                if (name.isNotEmpty()) {
                    out += ExtCatalogActor(name = name, avatarUrl = readString(obj, plugin.fields.actorAvatar))
                }
            }
            return@withContext out
        }
        // 未配置专用演员搜索端点时，回退取搜索结果前若干条详情的演员列表匹配
        val listRes = fetchList(
            plugin = plugin,
            tab = ExtCatalogTab.SEARCH,
            sort = ExtCatalogSort.DEFAULT,
            period = ExtCatalogPeriod.WEEK,
            query = clean,
            page = 1,
            client = client,
        )
        val found = linkedMapOf<String, ExtCatalogActor>()
        listRes.items.take(4).forEach { itItem ->
            val detail = runCatching { fetchDetail(plugin, itItem, client) }.getOrNull()
            detail?.actors.orEmpty().forEach { actor ->
                found.putIfAbsent(actor.storageKey, actor)
            }
        }
        found.values.filter { it.name.contains(clean, ignoreCase = true) }
            .ifEmpty { found.values.toList() }
            .take(24)
    }

    /** 演员月榜/榜单（可选端点 actorRanking，支持 {section} 占位）。 */
    suspend fun fetchActorRanking(
        plugin: ExtSourcePlugin,
        sectionValue: String,
        client: OkHttpClient = AppGraph.http,
    ): List<ExtCatalogActor> = withContext(Dispatchers.IO) {
        val ep = plugin.endpoints.actorRanking ?: return@withContext emptyList()
        val vars = mapOf(
            "section" to sectionValue.ifBlank { ep.defaults["section"].orEmpty() },
            "cat" to sectionValue.ifBlank { ep.defaults["section"].orEmpty() },
            "period" to "monthly",
            "page" to "1",
        )
        val res = executeWithFallback(plugin, ep, vars, client)
        if (plugin.mode == ExtPluginMode.HTML) {
            val pageUrl = res.finalUrl.ifBlank { buildEndpointUrl(res.baseUrl, ep, vars) }
            return@withContext ExtCatalogService.parseActorRankingHtml(res.body, pageUrl)
        }
        emptyList()
    }

    /** 推导 HTML 插件的演员索引根路径（优先从 endpoints.actor 抽取目录前缀，缺省 /actors）。 */
    internal fun deriveHtmlActorsBasePath(plugin: ExtSourcePlugin): String {
        val actorPath = plugin.endpoints.actor?.path?.trim().orEmpty()
        if (actorPath.isNotEmpty()) {
            val clean = actorPath.substringBefore('?').substringBefore('{').trimEnd('/')
            if (clean.startsWith("/") && clean.length > 1) return clean
        }
        return "/actors"
    }

    /**
     * 女优/演员索引页（支持「推荐」分组页以及「有码 / 无码 / 欧美」分页索引）：
     * - 优先使用插件显式配置的 endpoints.actors / endpoints.actorsCategory；
     * - HTML 插件未显式配置时，按 actor 端点前缀自动推导 `{basePath}` 与 `{basePath}/{section}?page={page}`；
     * - JSON 插件未配置时优雅回退至 actorRanking。
     */
    suspend fun fetchActorsBrowse(
        plugin: ExtSourcePlugin,
        sectionValue: String = "",
        page: Int = 1,
        client: OkHttpClient = AppGraph.http,
    ): ExtCatalogActorsPage = withContext(Dispatchers.IO) {
        val safePage = page.coerceAtLeast(1)
        val cleanSection = sectionValue.trim().lowercase(Locale.ROOT)
            .let { if (it == "recommend" || it == "all") "" else it }
        val isRecommend = cleanSection.isEmpty()
        val htmlBasePath = deriveHtmlActorsBasePath(plugin)
        val ep = if (isRecommend) {
            plugin.endpoints.actors
                ?: if (plugin.mode == ExtPluginMode.HTML) ExtPluginEndpoint(path = htmlBasePath, pageSize = 50) else null
        } else {
            plugin.endpoints.actorsCategory
                ?: if (plugin.mode == ExtPluginMode.HTML) ExtPluginEndpoint(path = "$htmlBasePath/{section}?page={page}", pageSize = 50) else null
        }
        if (ep == null) {
            val fallback = fetchActorRanking(plugin, cleanSection.ifBlank { "censored" }, client)
            return@withContext ExtCatalogActorsPage(
                groups = emptyList(),
                actors = fallback,
                page = 1,
                hasNext = false,
                pageUrl = plugin.baseUrl,
            )
        }
        val vars = mapOf(
            "section" to cleanSection,
            "cat" to cleanSection,
            "page" to safePage.toString(),
            "limit" to ep.defaults["limit"].orEmpty().ifBlank { ep.pageSize.toString() },
        )
        val res = executeWithFallback(plugin, ep, vars, client)
        val pageUrl = res.finalUrl.ifBlank { buildEndpointUrl(res.baseUrl, ep, vars) }
        if (plugin.mode == ExtPluginMode.HTML) {
            return@withContext ExtCatalogService.parseActorsPageHtml(res.body, pageUrl, safePage)
        }
        val root = JSONObject(res.body)
        ensureApiOk(root)
        val arr = resolveArray(root, ep.itemsPath) ?: findFirstArray(root) ?: JSONArray()
        val imgBase = plugin.image.baseUrl.ifBlank { plugin.webBaseUrl.ifBlank { res.baseUrl } }
        val f = plugin.fields
        val actors = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = readString(obj, f.actorName).trim()
                if (name.isEmpty()) continue
                val aid = readString(obj, f.actorId).trim().ifBlank { name }
                val rawUrl = readString(obj, f.actorUrl)
                val profileUrl = if (isHttpUrl(rawUrl)) rawUrl else "${res.baseUrl}$ACTOR_URL_MARKER${encodeSegment(aid)}"
                add(
                    ExtCatalogActor(
                        name = name,
                        avatarUrl = resolveMediaUrl(readString(obj, f.actorAvatar), imgBase),
                        profileUrl = profileUrl,
                    ),
                )
            }
        }
        val hasNext = ep.path.contains("{page}") && actors.size >= ep.pageSize.coerceAtLeast(1)
        ExtCatalogActorsPage(
            groups = emptyList(),
            actors = actors,
            page = safePage,
            hasNext = hasNext,
            pageUrl = pageUrl,
        )
    }

    /** Top250 等独立榜单端点（可选端点 topRanking，支持 {section} 等占位）。 */
    suspend fun fetchTopRanking(
        plugin: ExtSourcePlugin,
        sectionValue: String = "",
        page: Int = 1,
        client: OkHttpClient = AppGraph.http,
    ): ExtCatalogPage = withContext(Dispatchers.IO) {
        val ep = plugin.endpoints.topRanking ?: error("当前插件未配置 topRanking 端点")
        val vars = mapOf(
            "section" to sectionValue,
            "cat" to sectionValue,
            "page" to page.coerceAtLeast(1).toString(),
        )
        val res = executeWithFallback(plugin, ep, vars, client)
        if (plugin.mode == ExtPluginMode.HTML) {
            val pageUrl = res.finalUrl.ifBlank { buildEndpointUrl(res.baseUrl, ep, vars) }
            return@withContext ExtCatalogService.parseListHtml(res.body, pageUrl, page, forPlugin = true)
        }
        parseListJson(plugin, ep, res.body, res.baseUrl, page)
    }

    private fun fallbackHtmlListEndpoint(plugin: ExtSourcePlugin): ExtPluginEndpoint =
        plugin.endpoints.latest ?: ExtPluginEndpoint(path = "/")

    private suspend fun executeDirectOrEndpoint(
        plugin: ExtSourcePlugin,
        endpoint: ExtPluginEndpoint,
        vars: Map<String, String>,
        directUrl: String?,
        client: OkHttpClient,
    ): PluginHttpResult {
        if (!directUrl.isNullOrBlank()) {
            val base = runCatching { URI(directUrl).let { "${it.scheme}://${it.rawAuthority}" } }.getOrDefault(plugin.baseUrl)
            return executeRequestWithSession(plugin, directUrl, client)
        }
        return executeWithFallback(plugin, endpoint, vars, client)
    }

    private fun appendPageParamIfAbsent(url: String, page: Int): String {
        if (Regex("[?&]page=").containsMatchIn(url)) {
            return url.replace(Regex("([?&]page=)\\d+"), "\$1$page")
        }
        val sep = if (url.contains('?')) "&" else "?"
        return "$url${sep}page=$page"
    }

    internal fun parseListJson(
        plugin: ExtSourcePlugin,
        endpoint: ExtPluginEndpoint,
        rawJson: String,
        usedBase: String,
        page: Int,
    ): ExtCatalogPage {
        val root = JSONObject(rawJson)
        ensureApiOk(root)
        val arr = resolveArray(root, endpoint.itemsPath)
            ?: findFirstArray(root)
            ?: JSONArray()
        val f = plugin.fields
        val imgBase = plugin.image.baseUrl.ifBlank { plugin.webBaseUrl.ifBlank { usedBase } }
        val items = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseItemObject(obj, f, plugin, usedBase, imgBase)?.let { add(it) }
            }
        }
        val explicitHasNext = endpoint.hasNextPath.takeIf { it.isNotBlank() }?.let { path ->
            val v = resolveValue(root, path)
            when (v) {
                is Boolean -> v
                is Number -> v.toInt() > 0
                is String -> v.equals("true", true) || v == "1"
                else -> null
            }
        }
        val hasPageParam = endpoint.path.contains("{page}")
        val hasNext = explicitHasNext ?: (hasPageParam && items.size >= endpoint.pageSize.coerceAtLeast(1))
        return ExtCatalogPage(
            items = items,
            page = page,
            hasNext = hasNext,
            pageUrl = usedBase,
            latestItems = if (page == 1) items.take(12) else emptyList(),
            sectionLinks = buildSectionLinks(plugin),
        )
    }

    internal fun parseDetailJson(
        plugin: ExtSourcePlugin,
        endpoint: ExtPluginEndpoint,
        rawJson: String,
        fallbackItem: ExtCatalogItem,
        usedBase: String,
    ): ExtCatalogDetail {
        val root = JSONObject(rawJson)
        ensureApiOk(root)
        val obj = endpoint.rootPath.takeIf { it.isNotBlank() }
            ?.let { resolveObject(root, it) }
            ?: root.optJSONObject("data")?.optJSONObject("movie")
            ?: root.optJSONObject("data")?.optJSONObject("item")
            ?: root.optJSONObject("data")
            ?: root
        val f = plugin.fields
        val imgBase = plugin.image.baseUrl.ifBlank { plugin.webBaseUrl.ifBlank { usedBase } }
        val parsedItem = parseItemObject(obj, f, plugin, usedBase, imgBase) ?: fallbackItem
        val samples = extractImageList(obj, f.sampleUrls, imgBase).ifEmpty { fallbackItem.sampleUrls }
        val mergedItem = parsedItem.copy(
            id = parsedItem.id.ifBlank { fallbackItem.id },
            code = parsedItem.code.ifBlank { fallbackItem.code },
            title = parsedItem.title.ifBlank { fallbackItem.title },
            coverUrl = parsedItem.coverUrl.ifBlank { fallbackItem.coverUrl },
            sampleUrls = samples,
            detailUrl = parsedItem.detailUrl.ifBlank { fallbackItem.detailUrl },
            rating = if (parsedItem.rating > 0f) parsedItem.rating else fallbackItem.rating,
            ratingCount = if (parsedItem.ratingCount > 0) parsedItem.ratingCount else fallbackItem.ratingCount,
            hasSub = parsedItem.hasSub || fallbackItem.hasSub,
            hasMagnet = parsedItem.hasMagnet || fallbackItem.hasMagnet,
            isHd = parsedItem.isHd || fallbackItem.isHd,
            is4k = parsedItem.is4k || fallbackItem.is4k,
            isLtx = parsedItem.isLtx || fallbackItem.isLtx,
        )
        val tags = extractStringListFromFields(obj, f.tags)
        val metaPairs = mutableListOf<Pair<String, String>>()
        val metaLinks = linkedMapOf<String, String>()
        if (mergedItem.code.isNotBlank()) metaPairs += "编号" to mergedItem.code
        if (mergedItem.date.isNotBlank()) metaPairs += "日期" to mergedItem.date
        val duration = readString(obj, f.duration)
        if (duration.isNotBlank()) metaPairs += "时长" to duration
        listOf(
            "导演" to f.director,
            "制作" to f.maker,
            "发行" to f.publisher,
            "系列" to f.series,
        ).forEach { (label, candidates) ->
            val v = extractEntityNameAndLink(obj, candidates, plugin, usedBase, label)
            if (v.first.isNotBlank()) {
                metaPairs += label to v.first
                if (v.second.isNotBlank()) metaLinks[label] = v.second
            }
        }
        val actors = extractActors(obj, f, plugin, usedBase, imgBase)
        val actorItems = parseItemListFromObjectOrRoot(obj, root, f.actorItems, f, plugin, usedBase, imgBase, mergedItem.id)
        val relatedItems = parseItemListFromObjectOrRoot(obj, root, f.relatedItems, f, plugin, usedBase, imgBase, mergedItem.id)
        val description = readString(obj, f.description)
        val embeddedMagnets = parseMagnetsArray(obj.optJSONArray("magnets"), f)
        val gallery = buildList {
            if (mergedItem.coverUrl.isNotBlank()) add(mergedItem.coverUrl)
            samples.forEach { if (it !in this) add(it) }
        }
        return ExtCatalogDetail(
            item = mergedItem,
            metaPairs = metaPairs,
            metaLinks = metaLinks,
            tags = tags,
            galleryUrls = gallery,
            description = description,
            magnets = embeddedMagnets,
            rating = mergedItem.rating,
            ratingCount = mergedItem.ratingCount,
            actors = actors,
            actorItems = actorItems,
            relatedItems = relatedItems,
        )
    }

    internal fun parseMagnetsJson(
        plugin: ExtSourcePlugin,
        endpoint: ExtPluginEndpoint,
        rawJson: String,
    ): List<ExtCatalogMagnet> {
        val root = JSONObject(rawJson)
        ensureApiOk(root)
        val arr = resolveArray(root, endpoint.itemsPath) ?: findFirstArray(root) ?: return emptyList()
        return parseMagnetsArray(arr, plugin.fields)
    }

    internal fun parseReviewsJson(
        plugin: ExtSourcePlugin,
        endpoint: ExtPluginEndpoint,
        rawJson: String,
    ): List<ExtCatalogComment> {
        val root = JSONObject(rawJson)
        ensureApiOk(root)
        val arr = resolveArray(root, endpoint.itemsPath) ?: findFirstArray(root) ?: return emptyList()
        val f = plugin.fields
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val content = readString(obj, f.reviewContent).trim()
                if (content.isEmpty()) continue
                add(
                    ExtCatalogComment(
                        author = readString(obj, f.reviewAuthor).ifBlank { "匿名用户" },
                        content = content,
                        rating = readFloat(obj, f.reviewScore),
                        date = readString(obj, f.reviewDate).take(10),
                        likes = readInt(obj, f.reviewLikes),
                    ),
                )
            }
        }
    }

    private fun parseMagnetsArray(arr: JSONArray?, f: ExtPluginFields): List<ExtCatalogMagnet> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = readString(obj, f.magnetTitle).ifBlank { "磁力链接 ${i + 1}" }
                val rawMagnet = readString(obj, f.magnetUrl).trim()
                val magnet = when {
                    MAGNET_SCHEME_REGEX.matches(rawMagnet) -> rawMagnet
                    INFO_HASH_REGEX.matches(rawMagnet) -> ResourceLinkTools.buildMagnet(rawMagnet, title)
                    else -> continue
                }
                val isHd = readBooleanOrPositive(obj, f.magnetHd)
                val hasSub = readBooleanOrPositive(obj, f.magnetSub)
                val isLtx = readLtxFlag(obj, f.magnetLtx) || Regex("\\bltx\\b", RegexOption.IGNORE_CASE).containsMatchIn(title)
                val tags = buildList {
                    if (isHd) add("高清")
                    if (hasSub) add("字幕")
                    if (isLtx) add("LTX")
                }
                add(
                    ExtCatalogMagnet(
                        title = title,
                        magnet = magnet,
                        sizeText = readString(obj, f.magnetSize),
                        dateText = readString(obj, f.magnetDate).take(10),
                        tags = tags,
                        isHd = isHd,
                        hasSub = hasSub,
                        isLtx = isLtx,
                    ),
                )
            }
        }
    }

    private fun parseItemListFromObjectOrRoot(
        obj: JSONObject,
        root: JSONObject,
        candidates: List<String>,
        f: ExtPluginFields,
        plugin: ExtSourcePlugin,
        usedBase: String,
        imgBase: String,
        excludeId: String,
    ): List<ExtCatalogItem> {
        val dataObj = root.optJSONObject("data")
        val arr = candidates.firstNotNullOfOrNull { resolveArray(obj, it) }
            ?: dataObj?.let { d -> candidates.firstNotNullOfOrNull { resolveArray(d, it) } }
            ?: candidates.firstNotNullOfOrNull { resolveArray(root, it) }
            ?: return emptyList()
        val seen = HashSet<String>()
        if (excludeId.isNotBlank()) seen += excludeId
        return buildList {
            for (i in 0 until arr.length()) {
                val entry = arr.optJSONObject(i) ?: continue
                val item = parseItemObject(entry, f, plugin, usedBase, imgBase) ?: continue
                val key = item.id.ifBlank { item.storageKey }
                if (seen.add(key)) add(item)
                if (size >= 16) break
            }
        }
    }

    private fun parseItemObject(
        obj: JSONObject,
        f: ExtPluginFields,
        plugin: ExtSourcePlugin,
        usedBase: String,
        imgBase: String,
    ): ExtCatalogItem? {
        val id = readString(obj, f.id).trim()
        val code = readString(obj, f.code).trim()
        val title = readString(obj, f.title).trim().ifBlank { code }
        if (title.isEmpty() && id.isEmpty()) return null
        val resolvedId = id.ifBlank { code.ifBlank { title.hashCode().toString() } }
        val cover = resolveMediaUrl(readString(obj, f.coverUrl), imgBase)
        val samples = extractImageList(obj, f.sampleUrls, imgBase).filterNot { it == cover }
        val rawDetailUrl = readString(obj, f.detailUrl)
        val detailUrl = when {
            isHttpUrl(rawDetailUrl) -> rawDetailUrl
            rawDetailUrl.startsWith("/") && plugin.webBaseUrl.isNotBlank() -> "${plugin.webBaseUrl}$rawDetailUrl"
            else -> "$usedBase$ITEM_URL_MARKER${encodeSegment(resolvedId)}"
        }
        val hasSub = readBooleanOrPositive(obj, f.hasSub)
        val isHd = readBooleanOrPositive(obj, f.isHd)
        val is4k = readBooleanOrPositive(obj, f.is4k)
        val isLtx = readLtxFlag(obj, f.isLtx)
        val hasMagnet = if (f.hasMagnet.any { resolveValue(obj, it) != null }) readBooleanOrPositive(obj, f.hasMagnet)
            else hasSub || isHd || is4k || isLtx
        val tags = extractStringListFromFields(obj, f.tags)
        val trailer = readBooleanOrPositive(obj, f.hasTrailer) || f.hasTrailer.any { field ->
            val url = (resolveValue(obj, field) as? String)?.trim().orEmpty()
            url.startsWith("/") || isHttpUrl(url)
        }
        val badge = when {
            hasSub -> "字幕"
            is4k -> "4K"
            isHd -> "高清"
            hasMagnet -> "有资源"
            isLtx -> "LTX"
            else -> ""
        }
        val referer = plugin.webBaseUrl.ifBlank { usedBase }
        return ExtCatalogItem(
            id = resolvedId,
            code = code,
            title = title.ifBlank { resolvedId },
            date = readString(obj, f.date).take(10),
            badge = badge,
            coverUrl = cover,
            sampleUrls = samples,
            detailUrl = detailUrl,
            referer = referer,
            rating = readFloat(obj, f.rating),
            ratingCount = readInt(obj, f.ratingCount),
            hasSub = hasSub,
            category = readString(obj, f.category),
            tags = tags,
            isHd = isHd,
            is4k = is4k,
            hasMagnet = hasMagnet,
            isLtx = isLtx,
            playable = readBooleanOrPositive(obj, f.playable),
            solo = readBooleanOrPositive(obj, f.solo),
            hasPictures = readBooleanOrPositive(obj, f.hasPictures) || samples.isNotEmpty(),
            hasTrailer = trailer,
            durationMinutes = catalogDurationMinutes(readString(obj, f.duration)),
        )
    }

    private fun extractActors(
        obj: JSONObject,
        f: ExtPluginFields,
        plugin: ExtSourcePlugin,
        usedBase: String,
        imgBase: String,
    ): List<ExtCatalogActor> {
        val arr = f.actors.firstNotNullOfOrNull { resolveArray(obj, it) } ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val el = arr.opt(i) ?: continue
                when (el) {
                    is JSONObject -> {
                        val name = readString(el, f.actorName).trim()
                        if (name.isEmpty()) continue
                        val aid = readString(el, f.actorId).trim().ifBlank { name }
                        val rawUrl = readString(el, f.actorUrl)
                        val profileUrl = if (isHttpUrl(rawUrl)) rawUrl else "$usedBase$ACTOR_URL_MARKER${encodeSegment(aid)}"
                        add(
                            ExtCatalogActor(
                                name = name,
                                avatarUrl = resolveMediaUrl(readString(el, f.actorAvatar), imgBase),
                                profileUrl = profileUrl,
                            ),
                        )
                    }
                    is String -> if (el.isNotBlank()) add(ExtCatalogActor(name = el.trim()))
                }
            }
        }
    }

    private fun extractEntityNameAndLink(
        obj: JSONObject,
        candidates: List<String>,
        plugin: ExtSourcePlugin,
        usedBase: String,
        label: String,
    ): Pair<String, String> {
        for (path in candidates) {
            val v = resolveValue(obj, path) ?: continue
            when (v) {
                is JSONObject -> {
                    val name = v.optString("name", "").trim().ifBlank { v.optString("title", "").trim() }
                    val id = v.optString("id", "").trim()
                    if (name.isNotBlank()) {
                        val url = "$usedBase$COLLECTION_URL_MARKER${encodeSegment(id.ifBlank { name })}?kind=${encodeParam(label)}"
                        return name to url
                    }
                }
                is String -> if (v.isNotBlank()) {
                    val url = if (plugin.endpoints.collection != null) {
                        "$usedBase$COLLECTION_URL_MARKER${encodeSegment(v.trim())}?kind=${encodeParam(label)}"
                    } else {
                        ""
                    }
                    return v.trim() to url
                }
            }
        }
        return "" to ""
    }

    internal data class PluginHttpResult(
        val baseUrl: String,
        val finalUrl: String,
        val body: String,
        val code: Int,
    )

    private val warmLocks = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()
    private const val WARM_TTL_MS = 20 * 60 * 1000L

    private suspend fun executeWithFallback(
        plugin: ExtSourcePlugin,
        endpoint: ExtPluginEndpoint,
        vars: Map<String, String>,
        client: OkHttpClient,
    ): PluginHttpResult {
        val bases = plugin.allBaseUrls
        var lastError: Exception? = null
        for ((index, base) in bases.withIndex()) {
            val target = buildEndpointUrl(base, endpoint, vars)
            try {
                val res = executeRequestWithSession(plugin, target, client)
                return res.copy(baseUrl = base)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (verify: ResourceVerificationRequiredException) {
                throw verify
            } catch (login: ExtLoginRequiredException) {
                // 需要登录的端点不静默切到备用站掩盖登录提示，直接上抛由 UI 展示登录入口
                throw login
            } catch (io: Exception) {
                runCatching { android.util.Log.e("ExtPluginHttp", "executeWithFallback failed base=$base target=$target err=${io.javaClass.simpleName}: ${io.message}") }
                lastError = io
                if (index == bases.lastIndex) throw io
            }
        }
        throw lastError ?: IOException("插件请求失败")
    }

    private fun findSavedVerification(plugin: ExtSourcePlugin, targetUrl: String): com.cloud123.app.core.SiteVerificationData? {
        if (plugin.mode != ExtPluginMode.HTML) return null
        val origin = ExtSessionCookieStore.originOf(targetUrl)
        if (origin.isBlank() || (plugin.allBaseUrls + plugin.webBaseUrl).none {
                ExtSessionCookieStore.originOf(it) == origin
            }) return null
        return runCatching { ResourceSourcePrefs.loadSiteVerification(targetUrl) }.getOrNull()
            ?.takeIf { it.cookie.isNotBlank() }
    }

    /** 首次访问某个站点源时，先请求一次根路径换取站点下发的访客会话 Cookie（如搜索接口依赖会话）。 */
    private suspend fun warmUpSession(plugin: ExtSourcePlugin, baseUrl: String, client: OkHttpClient, force: Boolean) {
        val origin = ExtSessionCookieStore.originOf(baseUrl).ifBlank { baseUrl.trimEnd('/') }
        if (origin.isBlank()) return
        // 用户已有网页登录/验证凭证时，不再强制用匿名首页预热覆盖已登录会话
        if (force && findSavedVerification(plugin, baseUrl) != null) return
        val lock = warmLocks.getOrPut(origin) { kotlinx.coroutines.sync.Mutex() }
        if (!force && System.currentTimeMillis() - ExtSessionCookieStore.lastWarmAt(origin) < WARM_TTL_MS) return
        lock.lock()
        try {
            val warmUrl = "$origin/"
            val headers = buildHeadersFor(plugin, warmUrl, cookieOverride = null)
            val req = Request.Builder().url(warmUrl)
            headers.forEach { (k, v) -> req.header(k, v) }
            val noRedirectClient = client.newBuilder().followRedirects(false).followSslRedirects(false).build()
            try {
                val warmOutcome = CancellableHttp.use(noRedirectClient.newCall(req.build())) { res, job ->
                    val setCookies = res.headers("Set-Cookie")
                    val body = res.body?.byteStream()?.use { input ->
                        BoundedInput.read(input, MAX_RESPONSE_BYTES) { job.ensureActive() }.toString(Charsets.UTF_8)
                    }.orEmpty()
                    val code = res.code
                    val location = res.header("Location").orEmpty()
                    val redirectToLogin = code in listOf(301, 302, 303, 307, 308) &&
                        location.isNotBlank() &&
                        isLoginRedirectUrl(runCatching { URI(warmUrl).resolve(location).toString() }.getOrDefault(location))
                    if (!redirectToLogin) {
                        ExtSessionCookieStore.updateFromResponse(
                            warmUrl,
                            ExtSessionCookieStore.cookieHeaderFor(warmUrl),
                            setCookies,
                            markWarm = true,
                        )
                    }
                    Triple(code, location, body)
                }
                var nextWarmUrl = if (warmOutcome.first in listOf(301, 302, 303, 307, 308) && warmOutcome.second.isNotBlank()) {
                    runCatching { URI(warmUrl).resolve(warmOutcome.second).toString() }.getOrDefault("")
                } else ""
                var confirmHref = if (plugin.mode == ExtPluginMode.HTML && isOver18ConfirmPage(warmOutcome.third)) {
                    val doc = org.jsoup.Jsoup.parse(warmOutcome.third, warmUrl)
                    doc.select("a[href*='respond=1'], a[href*='/over18']").firstOrNull()?.attr("href")?.trim().orEmpty()
                } else ""
                if (confirmHref.isNotEmpty()) {
                    nextWarmUrl = runCatching { URI(warmUrl).resolve(confirmHref).toString() }.getOrDefault("")
                }
                // 跟随确认链接（含其 302 跳回首页）最多 4 跳，确保 over18 与刷新后的会话 Cookie 一并落库
                var hops = 0
                while (nextWarmUrl.isNotBlank() && !isLoginRedirectUrl(nextWarmUrl) && hops < 4) {
                    hops += 1
                    val curUrl = nextWarmUrl
                    val hopHeaders = buildHeadersFor(plugin, curUrl, cookieOverride = null)
                    val r2 = Request.Builder().url(curUrl)
                    hopHeaders.forEach { (k, v) -> r2.header(k, v) }
                    val hop = runCatching {
                        noRedirectClient.newCall(r2.build()).execute().use { res2 ->
                            val body2 = res2.body?.string().orEmpty()
                            val loc2 = res2.header("Location").orEmpty()
                            val hopRedirectToLogin = res2.code in listOf(301, 302, 303, 307, 308) &&
                                loc2.isNotBlank() &&
                                isLoginRedirectUrl(runCatching { URI(curUrl).resolve(loc2).toString() }.getOrDefault(loc2))
                            if (!hopRedirectToLogin) {
                                ExtSessionCookieStore.updateFromResponse(
                                    curUrl,
                                    ExtSessionCookieStore.cookieHeaderFor(curUrl),
                                    res2.headers("Set-Cookie"),
                                    markWarm = true,
                                )
                            }
                            Triple(res2.code, loc2, body2)
                        }
                    }.getOrNull() ?: break
                    confirmHref = if (plugin.mode == ExtPluginMode.HTML && isOver18ConfirmPage(hop.third)) {
                        org.jsoup.Jsoup.parse(hop.third, curUrl)
                            .select("a[href*='respond=1'], a[href*='/over18']").firstOrNull()?.attr("href")?.trim().orEmpty()
                    } else ""
                    nextWarmUrl = when {
                        confirmHref.isNotEmpty() -> runCatching { URI(curUrl).resolve(confirmHref).toString() }.getOrDefault("")
                        hop.first in listOf(301, 302, 303, 307, 308) && hop.second.isNotBlank() ->
                            runCatching { URI(curUrl).resolve(hop.second).toString() }.getOrDefault("")
                        else -> ""
                    }
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // 预热失败不阻断主请求（部分站点不需要预取会话）
            }
        } finally {
            lock.unlock()
        }
        ExtSessionCookieStore.markWarm(origin)
    }

    internal fun buildHeadersFor(
        plugin: ExtSourcePlugin,
        targetUrl: String,
        cookieOverride: String?,
        savedCredsOverride: com.cloud123.app.core.SiteVerificationData? = null,
    ): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        // 默认浏览器 UA 与语言（插件未显式声明时使用移动端 WebView 兼容 UA）
        headers["User-Agent"] = MOBILE_BROWSER_UA
        headers["Accept-Language"] = "en-US,en;q=0.9,zh;q=0.8"
        extraRequestHeaders(plugin).forEach { (k, v) -> headers[k] = v }

        val savedCreds = savedCredsOverride ?: findSavedVerification(plugin, targetUrl)
        if (savedCreds?.userAgent?.isNotBlank() == true) {
            headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { headers.remove(it.key) }
            headers["User-Agent"] = savedCreds.userAgent
        }
        // HTML 模式默认补齐 over18=1 与 list_mode=v，避免年龄弹窗拦截与缺图列表模式
        var mergedCookie = if (plugin.mode == ExtPluginMode.HTML) "over18=1; list_mode=v" else ""
        val pluginCookie = headers.entries.firstOrNull { it.key.equals("Cookie", true) }?.value.orEmpty()
        if (pluginCookie.isNotEmpty()) mergedCookie = mergeCookies(mergedCookie, pluginCookie)

        val sessionCookie = if (plugin.mode == ExtPluginMode.HTML) ExtSessionCookieStore.cookieHeaderFor(targetUrl) else ""
        val savedCookie = savedCreds?.cookie?.trim().orEmpty()
        val sessionUpdatedAt = if (plugin.mode == ExtPluginMode.HTML) ExtSessionCookieStore.lastUpdatedAt(targetUrl) else 0L
        val savedUpdatedAt = savedCreds?.updatedAt ?: 0L
        // 若登录后服务端下发了新的轮换会话 Cookie（sessionUpdatedAt > savedUpdatedAt），优先使用轮换后的新会话；
        // 否则（含刚通过网页登录写回后）优先使用用户网页验证 Cookie。
        if (savedCookie.isNotEmpty() && sessionCookie.isNotEmpty() && sessionUpdatedAt > savedUpdatedAt) {
            mergedCookie = mergeCookies(mergedCookie, savedCookie)
            mergedCookie = mergeCookies(mergedCookie, sessionCookie)
        } else {
            if (sessionCookie.isNotEmpty()) mergedCookie = mergeCookies(mergedCookie, sessionCookie)
            if (savedCookie.isNotEmpty()) mergedCookie = mergeCookies(mergedCookie, savedCookie)
        }
        if (cookieOverride != null) mergedCookie = mergeCookies(mergedCookie, cookieOverride)
        // 语言锁定：站点可能下发繁体语言 Cookie 导致演员名/字段变繁体，这里按插件 Accept-Language 强制统一 locale
        val langHeader = (headers["Accept-Language"] ?: "en-US,en;q=0.9").lowercase(Locale.ROOT)
        val targetLocale = when {
            langHeader.startsWith("en") -> "en"
            langHeader.startsWith("zh-tw") || langHeader.startsWith("zh-hk") -> "zh_tw"
            langHeader.startsWith("zh") -> "zh"
            else -> "en"
        }
        mergedCookie = forceCookieValue(mergedCookie, "locale", targetLocale)
        headers.entries.filter { it.key.equals("Cookie", true) }.map { it.key }.forEach { headers.remove(it) }
        if (mergedCookie.isNotEmpty()) headers["Cookie"] = mergedCookie
        if (plugin.mode == ExtPluginMode.JSON) {
            headers["Accept"] = "application/json,text/plain,*/*"
        } else {
            headers["Accept"] = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
        }
        headers["Referer"] = headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value
            ?: (plugin.webBaseUrl.ifBlank { plugin.baseUrl }.trimEnd('/') + "/")
        return headers
    }

    internal fun isLoginRedirectUrl(url: String): Boolean {
        val path = runCatching { URI(url.trim()).path.orEmpty().lowercase(Locale.ROOT) }
            .getOrDefault(url.trim().lowercase(Locale.ROOT))
        return path == "/login" || path.startsWith("/login/") || path == "/auth/signin"
    }

    private suspend fun executeRequestWithSession(
        plugin: ExtSourcePlugin,
        targetUrl: String,
        client: OkHttpClient,
    ): PluginHttpResult {
        if (plugin.mode == ExtPluginMode.HTML) {
            warmUpSession(plugin, targetUrl, client, force = false)
        }
        var res = doFollowRequest(plugin, targetUrl, client, maxRedirects = 5)
        if (plugin.mode == ExtPluginMode.HTML && isLoginRedirectResult(res)) {
            // 可能是访客会话过期或被跳转登录：强制重取一次会话再试一次
            warmUpSession(plugin, targetUrl, client, force = true)
            val retry = doFollowRequest(plugin, targetUrl, client, maxRedirects = 5)
            if (isLoginRedirectResult(retry)) {
                throw ExtLoginRequiredException(
                    loginUrl = loginDestination(retry.finalUrl.ifBlank { plugin.webBaseUrl.ifBlank { plugin.baseUrl } }, retry.body),
                    message = "请先登录后查看该内容",
                )
            }
            res = retry
        }
        if (plugin.mode == ExtPluginMode.HTML && isStandaloneLoginPage(res.body, res.finalUrl)) {
            throw ExtLoginRequiredException(
                loginUrl = res.finalUrl.ifBlank { plugin.webBaseUrl.ifBlank { plugin.baseUrl } },
                message = "请先登录后查看该内容",
            )
        }
        if (ResourceLinkTools.isGeoBlockedResponse(res.body)) {
            error(ResourceLinkTools.GEO_BLOCKED_MESSAGE)
        }
        if (res.code == 429) error("请求过于频繁，请稍后重试")
        if (res.code !in 200..299) error("HTTP ${res.code}（${targetUrl.substringBefore('?')}）")
        return res
    }

    private fun isLoginRedirectResult(res: PluginHttpResult): Boolean {
        val path = runCatching { URI(res.finalUrl).path.orEmpty() }.getOrDefault("")
        if (path == "/login" || path == "/auth/signin" || path.startsWith("/login/")) return true
        if (isHtmlLoginRedirectScript(res.body)) return true
        return isStandaloneLoginPage(res.body, res.finalUrl)
    }

    private val loginScript = Regex("""\bwindow\.location(?:\.href)?\s*=\s*['"](/login|/auth/signin)['"]""")

    internal fun isHtmlLoginRedirectScript(body: String): Boolean = loginScript.containsMatchIn(body.take(12_000))

    // 站点可能只返回一段跳转脚本。重新打开原分区会再次得到没有正文的中间页。
    internal fun loginDestination(url: String, body: String): String {
        if (isLoginRedirectUrl(url)) return url
        val path = loginScript.find(body.take(12_000))?.groupValues?.get(1) ?: return url
        return runCatching { URI(url).resolve(path).toString() }.getOrDefault(url)
    }

    internal fun isStandaloneLoginPage(body: String, pageUrl: String): Boolean {
        val path = runCatching { URI(pageUrl).path.orEmpty() }.getOrDefault("")
        if (path == "/login" || path.startsWith("/login?") || path == "/auth/signin") return true
        val doc = runCatching { org.jsoup.Jsoup.parse(body.take(120_000)) }.getOrNull() ?: return false
        val hasForm = doc.select(".auth-panel form[action*='signin'], .auth-panel form[action*='login'], .form-panel form[action*='/auth/'], form[action*='/auth/signin'], form[action*='/login']").isNotEmpty()
        val title = doc.title().lowercase(Locale.ROOT)
        val titleIsLogin = title.contains("登入") || title.contains("登录") || title.contains("log in") || title.contains("sign in")
        return hasForm && titleIsLogin
    }

    private fun isOver18ConfirmPage(body: String): Boolean =
        body.contains("over18-modal") && body.contains("modal is-active over18-modal")

    private suspend fun doFollowRequest(
        plugin: ExtSourcePlugin,
        startUrl: String,
        client: OkHttpClient,
        maxRedirects: Int,
    ): PluginHttpResult {
        // 禁用自动跟随，手动记录每一跳 Set-Cookie 与合并 Cookie（OkHttp 默认 CookieJar 不持久化 Set-Cookie）
        val noRedirectClient = client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        var currentUrl = startUrl
        var runningCookie = buildHeadersFor(plugin, currentUrl, cookieOverride = null)[
            "Cookie"
        ].orEmpty()
        repeat(maxRedirects + 1) { hop ->
            val headers = buildHeadersFor(plugin, currentUrl, cookieOverride = runningCookie)
            val req = Request.Builder().url(currentUrl)
            headers.forEach { (k, v) -> req.header(k, v) }
            val hopResult = CancellableHttp.use(noRedirectClient.newCall(req.build())) { res, job ->
                val code = res.code
                val location = res.header("Location")
                val isRedirectToLogin = code in listOf(301, 302, 303, 307, 308) &&
                    !location.isNullOrBlank() &&
                    isLoginRedirectUrl(runCatching { URI(currentUrl).resolve(location).toString() }.getOrDefault(location))
                val setCookies = res.headers("Set-Cookie")
                if (setCookies.isNotEmpty()) {
                    runningCookie = ExtSessionCookieStore.mergeSetCookies(runningCookie, setCookies)
                    // 跳转登录页响应附带的匿名会话 Cookie 不写入会话库，防止覆盖或污染已有登录态
                    if (!isRedirectToLogin && !isLoginRedirectUrl(currentUrl)) {
                        ExtSessionCookieStore.updateFromResponse(currentUrl, runningCookie, setCookies)
                    }
                }
                if (code in listOf(301, 302, 303, 307, 308) && !location.isNullOrBlank()) {
                    return@use Triple(code, location, "")
                }
                val text = res.body?.byteStream()?.use { input ->
                    try {
                        BoundedInput.read(input, MAX_RESPONSE_BYTES) { job.ensureActive() }.toString(Charsets.UTF_8)
                    } catch (_: IllegalArgumentException) {
                        error("响应内容超过 4 MB 上限")
                    }
                }.orEmpty()
                Triple(code, location.orEmpty(), text)
            }
            val (code, location, body) = hopResult
            if (ResourceLinkTools.isAntiBotResponse(code, body)) {
                throw ResourceVerificationRequiredException(
                    siteName = plugin.name,
                    verifyUrl = plugin.webBaseUrl.ifBlank { currentUrl },
                    message = ResourceLinkTools.ANTI_BOT_MESSAGE,
                )
            }
            if (code in listOf(301, 302, 303, 307, 308) && location.isNotEmpty()) {
                val nextUrl = runCatching { URI(currentUrl).resolve(location).toString() }.getOrDefault("")
                if (nextUrl.isBlank()) error("跳转地址无效")
                currentUrl = nextUrl
                return@repeat
            }
            val baseUrl = plugin.allBaseUrls.firstOrNull { b ->
                val hostB = runCatching { URI(b).host }.getOrNull()
                val hostCur = runCatching { URI(currentUrl).host }.getOrNull()
                !hostB.isNullOrBlank() && hostB.equals(hostCur, ignoreCase = true)
            } ?: plugin.baseUrl
            return PluginHttpResult(baseUrl = baseUrl, finalUrl = currentUrl, body = body, code = code)
        }
        error("请求跳转次数过多")
    }

    private fun ensureApiOk(root: JSONObject) {
        if (root.has("success")) {
            val s = root.opt("success")
            val ok = when (s) {
                is Boolean -> s
                is Number -> s.toInt() == 1
                is String -> s.equals("true", true) || s == "1"
                else -> true
            }
            if (!ok) {
                val msg = root.optString("message", "").trim().ifBlank { "接口返回失败" }
                error(msg)
            }
        }
    }

    internal fun resolveDetailId(plugin: ExtSourcePlugin, item: ExtCatalogItem): String {
        if (plugin.mode == ExtPluginMode.HTML) {
            val detailUrl = item.detailUrl.trim()
            if (isHttpUrl(detailUrl) && !detailUrl.contains(ITEM_URL_MARKER)) {
                val isHashId = item.id.isBlank() || item.id.trim() == detailUrl.hashCode().toString()
                if (isHashId) {
                    val seg = detailUrl.substringBefore('?').substringBefore('#')
                        .trimEnd('/').substringAfterLast('/').trim()
                    if (seg.isNotEmpty()) return seg
                }
            }
        }
        return resolveItemId(item)
    }

    internal fun forceCookieValue(cookieHeader: String, name: String, value: String): String {
        val map = LinkedHashMap<String, String>()
        cookieHeader.split(';').forEach { part ->
            val eq = part.indexOf('=')
            if (eq > 0) {
                val k = part.substring(0, eq).trim()
                if (k.isNotEmpty() && !k.equals(name, ignoreCase = true)) {
                    map[k] = part.substring(eq + 1).trim()
                }
            }
        }
        map[name] = value
        return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    internal fun mergeCookies(baseCookie: String, overrideCookie: String): String {
        val merged = LinkedHashMap<String, String>()
        listOf(baseCookie, overrideCookie).forEach { raw ->
            raw.split(';').forEach { part ->
                val eq = part.indexOf('=')
                if (eq > 0) {
                    val key = part.substring(0, eq).trim()
                    val value = part.substring(eq + 1).trim()
                    if (key.isNotEmpty()) merged[key] = value
                }
            }
        }
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private fun resolveItemId(item: ExtCatalogItem): String =
        item.id.trim().ifBlank { extractMarkerId(item.detailUrl, ITEM_URL_MARKER) }
            .ifBlank { item.detailUrl.substringAfterLast('/').substringBefore('?') }
            .ifBlank { item.code.trim() }

    private fun extractMarkerId(url: String, marker: String): String {
        val idx = url.indexOf(marker)
        if (idx < 0) return ""
        val raw = url.substring(idx + marker.length).substringBefore('?').substringBefore('#')
        return runCatching { java.net.URLDecoder.decode(raw, Charsets.UTF_8.name()) }.getOrDefault(raw)
    }

    private fun resolveValue(root: JSONObject, path: String): Any? {
        if (path.isBlank()) return null
        val parts = path.split('.')
        var cur: Any? = root
        for (part in parts) {
            cur = when (cur) {
                is JSONObject -> if (cur.has(part) && !cur.isNull(part)) cur.opt(part) else return null
                is JSONArray -> part.toIntOrNull()?.let { idx -> cur.opt(idx) } ?: return null
                else -> return null
            }
        }
        return cur
    }

    private fun resolveObject(root: JSONObject, path: String): JSONObject? =
        resolveValue(root, path) as? JSONObject

    private fun resolveArray(root: JSONObject, path: String): JSONArray? =
        resolveValue(root, path) as? JSONArray

    private fun findFirstArray(root: JSONObject): JSONArray? {
        val data = root.opt("data")
        if (data is JSONArray) return data
        if (data is JSONObject) {
            listOf("movies", "items", "list", "results", "rankings", "magnets", "reviews").forEach { key ->
                data.optJSONArray(key)?.let { return it }
            }
        }
        listOf("movies", "items", "list", "results", "rankings").forEach { key ->
            root.optJSONArray(key)?.let { return it }
        }
        return null
    }

    private fun readString(obj: JSONObject, candidates: List<String>): String {
        for (path in candidates) {
            val v = resolveValue(obj, path) ?: continue
            val s = when (v) {
                is String -> v.trim()
                is Number -> v.toString()
                is JSONObject -> v.optString("name", "").trim().ifBlank { v.optString("title", "").trim() }
                else -> ""
            }
            if (s.isNotEmpty() && s != "null") return s
        }
        return ""
    }

    private fun readFloat(obj: JSONObject, candidates: List<String>): Float {
        for (path in candidates) {
            val v = resolveValue(obj, path) ?: continue
            val f = when (v) {
                is Number -> v.toFloat()
                is String -> v.trim().toFloatOrNull()
                else -> null
            }
            if (f != null && f.isFinite() && f > 0f) return f
        }
        return 0f
    }

    private fun readInt(obj: JSONObject, candidates: List<String>): Int {
        for (path in candidates) {
            val v = resolveValue(obj, path) ?: continue
            val n = when (v) {
                is Number -> v.toInt()
                is String -> v.trim().toIntOrNull()
                else -> null
            }
            if (n != null && n > 0) return n
        }
        return 0
    }

    private fun readBooleanOrPositive(obj: JSONObject, candidates: List<String>): Boolean {
        for (path in candidates) {
            val v = resolveValue(obj, path) ?: continue
            when (v) {
                is Boolean -> if (v) return true
                is Number -> if (v.toDouble() > 0.0) return true
                is String -> if (v.equals("true", true) || (v.toIntOrNull() ?: 0) > 0) return true
            }
        }
        return false
    }

    private fun readLtxFlag(obj: JSONObject, candidates: List<String>): Boolean {
        for (path in candidates) {
            val v = resolveValue(obj, path) ?: continue
            when (v) {
                is Boolean -> if (v) return true
                is Number -> if (v.toDouble() > 0.0) return true
                is String -> {
                    val s = v.trim()
                    if (s.equals("true", true) || s == "1" || s.equals("ltx", true) || s.contains("LTX", true)) return true
                }
                is JSONObject -> {
                    val key = v.optString("key", "").trim()
                    val name = v.optString("name", "").trim()
                    if (key.equals("ltx", true) || name.contains("LTX", true)) return true
                }
                is JSONArray -> {
                    for (i in 0 until v.length()) {
                        val el = v.opt(i)
                        if (el is String && (el.equals("ltx", true) || el.contains("LTX", true))) return true
                        if (el is JSONObject) {
                            val key = el.optString("key", "").trim()
                            val name = el.optString("name", "").trim()
                            if (key.equals("ltx", true) || name.contains("LTX", true)) return true
                        }
                    }
                }
            }
        }
        return false
    }

    private fun extractImageList(obj: JSONObject, candidates: List<String>, imgBase: String): List<String> {
        val out = LinkedHashSet<String>()
        for (path in candidates) {
            val arr = resolveArray(obj, path) ?: continue
            for (i in 0 until arr.length()) {
                val el = arr.opt(i) ?: continue
                val raw = when (el) {
                    is String -> el.trim()
                    is JSONObject -> listOf("large_url", "origin_url", "url", "src", "thumb_url", "small_url")
                        .firstNotNullOfOrNull { k -> el.optString(k, "").trim().takeIf { it.isNotEmpty() } }
                        .orEmpty()
                    else -> ""
                }
                val resolved = resolveMediaUrl(raw, imgBase)
                if (resolved.isNotEmpty()) out += resolved
            }
            if (out.isNotEmpty()) break
        }
        return out.take(16)
    }

    private fun extractStringListFromFields(obj: JSONObject, candidates: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (path in candidates) {
            val field = resolveValue(obj, path)
            if (field is String) {
                field.split(',', '，', '|').map { it.trim() }.filterTo(out) { it.isNotEmpty() }
                continue
            }
            val arr = field as? JSONArray ?: continue
            for (i in 0 until arr.length()) {
                val el = arr.opt(i) ?: continue
                val s = when (el) {
                    is String -> el.trim()
                    is JSONObject -> el.optString("name", "").trim().ifBlank { el.optString("title", "").trim() }
                    else -> ""
                }
                if (s.isNotEmpty()) out += s
            }
        }
        return out.toList()
    }

    private fun resolveMediaUrl(raw: String, imgBase: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        return when {
            isHttpUrl(clean) -> clean
            clean.startsWith("//") -> "https:$clean"
            imgBase.isNotBlank() -> runCatching { URI("$imgBase/").resolve(clean.trimStart('/')).toString() }.getOrDefault("")
            else -> ""
        }
    }

    private fun parseEndpoint(obj: JSONObject?): ExtPluginEndpoint? {
        if (obj == null) return null
        val path = obj.optString("path", "").trim()
        if (path.isEmpty()) return null
        return ExtPluginEndpoint(
            path = path,
            itemsPath = obj.optString("itemsPath", "").trim(),
            rootPath = obj.optString("rootPath", "").trim(),
            hasNextPath = obj.optString("hasNextPath", "").trim(),
            pageSize = obj.optInt("pageSize", 24).coerceIn(1, 200),
            defaults = readStringMap(obj.optJSONObject("defaults")),
            filterMap = readStringMap(obj.optJSONObject("filterMap")),
            sortMap = readStringMap(obj.optJSONObject("sortMap")),
            tagMap = readStringMap(obj.optJSONObject("tagMap")),
            durationMap = readStringMap(obj.optJSONObject("durationMap")),
            tagGroups = obj.optJSONObject("tagGroups")?.let { groups ->
                groups.keys().asSequence().filter { it.isNotBlank() }.associateWith { name ->
                    readStringMap(groups.optJSONObject(name)) - "全部"
                }
            }.orEmpty(),
        )
    }

    private fun parseFields(obj: JSONObject?): ExtPluginFields {
        val d = ExtPluginFields()
        if (obj == null) return d
        fun listOrDefault(key: String, def: List<String>): List<String> {
            val v = obj.opt(key) ?: return def
            return when (v) {
                is String -> v.trim().takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: def
                is JSONArray -> readStringList(v).ifEmpty { def }
                else -> def
            }
        }
        return ExtPluginFields(
            id = listOrDefault("id", d.id),
            code = listOrDefault("code", d.code),
            title = listOrDefault("title", d.title),
            date = listOrDefault("date", d.date),
            coverUrl = listOrDefault("coverUrl", d.coverUrl),
            sampleUrls = listOrDefault("sampleUrls", d.sampleUrls),
            rating = listOrDefault("rating", d.rating),
            ratingCount = listOrDefault("ratingCount", d.ratingCount),
            hasSub = listOrDefault("hasSub", d.hasSub),
            hasMagnet = listOrDefault("hasMagnet", d.hasMagnet),
            isHd = listOrDefault("isHd", d.isHd),
            is4k = listOrDefault("is4k", d.is4k),
            isLtx = listOrDefault("isLtx", d.isLtx),
            category = listOrDefault("category", d.category),
            detailUrl = listOrDefault("detailUrl", d.detailUrl),
            tags = listOrDefault("tags", d.tags),
            playable = listOrDefault("playable", d.playable),
            solo = listOrDefault("solo", d.solo),
            hasTrailer = listOrDefault("hasTrailer", d.hasTrailer),
            hasPictures = listOrDefault("hasPictures", d.hasPictures),
            description = listOrDefault("description", d.description),
            duration = listOrDefault("duration", d.duration),
            maker = listOrDefault("maker", d.maker),
            director = listOrDefault("director", d.director),
            publisher = listOrDefault("publisher", d.publisher),
            series = listOrDefault("series", d.series),
            actors = listOrDefault("actors", d.actors),
            actorId = listOrDefault("actorId", d.actorId),
            actorName = listOrDefault("actorName", d.actorName),
            actorAvatar = listOrDefault("actorAvatar", d.actorAvatar),
            actorUrl = listOrDefault("actorUrl", d.actorUrl),
            magnetTitle = listOrDefault("magnetTitle", d.magnetTitle),
            magnetUrl = listOrDefault("magnetUrl", d.magnetUrl),
            magnetSize = listOrDefault("magnetSize", d.magnetSize),
            magnetDate = listOrDefault("magnetDate", d.magnetDate),
            magnetHd = listOrDefault("magnetHd", d.magnetHd),
            magnetSub = listOrDefault("magnetSub", d.magnetSub),
            magnetLtx = listOrDefault("magnetLtx", d.magnetLtx),
            reviewAuthor = listOrDefault("reviewAuthor", d.reviewAuthor),
            reviewContent = listOrDefault("reviewContent", d.reviewContent),
            reviewScore = listOrDefault("reviewScore", d.reviewScore),
            reviewDate = listOrDefault("reviewDate", d.reviewDate),
            reviewLikes = listOrDefault("reviewLikes", d.reviewLikes),
            actorItems = listOrDefault("actorItems", d.actorItems),
            relatedItems = listOrDefault("relatedItems", d.relatedItems),
        )
    }

    private fun readStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "").trim()
                if (s.isNotEmpty() && s != "null") add(s)
            }
        }
    }

    private fun readStringMap(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        val it = obj.keys()
        while (it.hasNext()) {
            val k = it.next().trim()
            val v = obj.optString(k, "").trim()
            if (k.isNotEmpty()) out[k] = v
        }
        return out
    }

    private fun readOptionList(arr: JSONArray?): List<ExtPluginOption> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val label = obj.optString("label", "").trim()
                val value = obj.optString("value", "").trim()
                if (label.isNotEmpty() && value.isNotEmpty()) {
                    add(ExtPluginOption(label = label, value = value))
                }
            }
        }
    }

    private fun mapValue(map: Map<String, String>, key: String, fallback: String): String {
        if (map.isEmpty()) return if (key.isEmpty()) fallback else key
        if (key.isEmpty()) return fallback
        return map[key] ?: map[key.lowercase(Locale.ROOT)] ?: fallback
    }

    private fun isHttpUrl(url: String): Boolean {
        val clean = url.trim()
        val uri = runCatching { URI(clean) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
    }

    private fun encodeParam(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun encodeSegment(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    private fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) {
                val v = b.toInt() and 0xFF
                append("0123456789abcdef"[v ushr 4])
                append("0123456789abcdef"[v and 0x0F])
            }
        }
    }
}
