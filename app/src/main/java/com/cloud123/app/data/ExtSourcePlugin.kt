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
            if (endpoints.actor != null) add("演员")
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
)

data class ExtPluginEndpoint(
    val path: String,
    val itemsPath: String = "",
    val rootPath: String = "",
    val hasNextPath: String = "",
    val pageSize: Int = 24,
    val defaults: Map<String, String> = emptyMap(),
    val filterMap: Map<String, String> = emptyMap(),
    val sortMap: Map<String, String> = emptyMap(),
)

data class ExtPluginEndpoints(
    val latest: ExtPluginEndpoint? = null,
    val rankings: ExtPluginEndpoint? = null,
    val search: ExtPluginEndpoint? = null,
    val detail: ExtPluginEndpoint? = null,
    val magnets: ExtPluginEndpoint? = null,
    val reviews: ExtPluginEndpoint? = null,
    val actor: ExtPluginEndpoint? = null,
    val collection: ExtPluginEndpoint? = null,
)

data class ExtPluginFields(
    val id: List<String> = listOf("id", "movie_id", "code"),
    val code: List<String> = listOf("number", "code", "serial"),
    val title: List<String> = listOf("title", "name"),
    val date: List<String> = listOf("release_date", "date", "published_at"),
    val coverUrl: List<String> = listOf("thumb_url", "cover_url", "cover", "poster"),
    val sampleUrls: List<String> = listOf("preview_images", "samples", "screenshots"),
    val rating: List<String> = listOf("score", "rating"),
    val ratingCount: List<String> = listOf("reviews_count", "rating_count", "score_count", "comments_count"),
    val hasSub: List<String> = listOf("has_cnsub", "has_sub", "subtitle"),
    val hasMagnet: List<String> = listOf("has_magnet", "has_download", "magnet_count"),
    val isHd: List<String> = listOf("is_hd", "hd"),
    val is4k: List<String> = listOf("is_4k", "uhd"),
    val category: List<String> = listOf("type", "category"),
    val detailUrl: List<String> = listOf("url", "detail_url"),
    val tags: List<String> = listOf("tags"),
    val description: List<String> = listOf("summary", "description", "plot"),
    val duration: List<String> = listOf("duration"),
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

    private val SUPPORTED_SIG_TYPES = setOf("none", "static_header", "timestamp_md5_dot")
    private val PLACEHOLDER_REGEX = Regex("\\{([A-Za-z0-9_]+)\\}")
    private val MAGNET_SCHEME_REGEX = Regex("^magnet:\\?.*", RegexOption.IGNORE_CASE)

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

    fun activeOrNull(): ExtSourcePlugin? = runCatching {
        if (!ResourceSourcePrefs.isExtPluginEnabled()) return null
        val raw = ResourceSourcePrefs.loadExtPluginJson()
        if (raw.isBlank()) return null
        ResourceSourcePrefs.cachedExtPlugin(raw)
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
            collection = parseEndpoint(epObj?.optJSONObject("collection")),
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
            put("sort", mappedSort)
            put("period", mappedPeriod)
            put("query", query.trim())
            put("q", query.trim())
            put("page", safePage.toString())
            put("limit", endpoint.defaults["limit"] ?: endpoint.pageSize.toString())
        }
        val (usedBase, payload) = executeWithFallback(plugin, endpoint, vars, client)
        if (plugin.mode == ExtPluginMode.HTML) {
            val pageUrl = buildEndpointUrl(usedBase, endpoint, vars)
            val parsed = ExtCatalogService.parseListHtml(payload, pageUrl, safePage)
            return@withContext parsed.copy(
                sectionLinks = buildSectionLinks(plugin).ifEmpty { parsed.sectionLinks },
            )
        }
        parseListJson(plugin, endpoint, payload, usedBase, safePage)
    }

    suspend fun fetchDetail(
        plugin: ExtSourcePlugin,
        item: ExtCatalogItem,
        client: OkHttpClient = AppGraph.http,
    ): ExtCatalogDetail = withContext(Dispatchers.IO) {
        val itemId = resolveItemId(item)
        require(itemId.isNotEmpty()) { "该条目缺少有效 ID，无法请求插件详情" }
        val detailEp = plugin.endpoints.detail
            ?: error("当前插件未配置 detail（详情）端点")
        val vars = mapOf("id" to itemId, "code" to item.code)
        val (usedBase, detailBody) = executeWithFallback(plugin, detailEp, vars, client)
        if (plugin.mode == ExtPluginMode.HTML) {
            val pageUrl = buildEndpointUrl(usedBase, detailEp, vars)
            return@withContext ExtCatalogService.parseDetailHtml(detailBody, item, pageUrl)
        }
        val baseDetail = parseDetailJson(plugin, detailEp, detailBody, item, usedBase)
        val magnets = plugin.endpoints.magnets?.let { magEp ->
            runCatching {
                val (_, magBody) = executeWithFallback(plugin, magEp, vars, client)
                parseMagnetsJson(plugin, magEp, magBody)
            }.getOrDefault(emptyList())
        }.orEmpty()
        val comments = plugin.endpoints.reviews?.let { revEp ->
            runCatching {
                val (_, revBody) = executeWithFallback(
                    plugin,
                    revEp,
                    vars + mapOf("page" to "1", "limit" to revEp.pageSize.toString()),
                    client,
                )
                parseReviewsJson(plugin, revEp, revBody)
            }.getOrDefault(emptyList())
        }.orEmpty()
        baseDetail.copy(
            magnets = magnets.ifEmpty { baseDetail.magnets },
            comments = comments.ifEmpty { baseDetail.comments },
            item = baseDetail.item.copy(hasMagnet = baseDetail.item.hasMagnet || magnets.isNotEmpty()),
        )
    }

    suspend fun fetchStills(
        plugin: ExtSourcePlugin,
        item: ExtCatalogItem,
        client: OkHttpClient = AppGraph.http,
    ): List<String> = withContext(Dispatchers.IO) {
        val itemId = resolveItemId(item)
        if (itemId.isEmpty()) return@withContext emptyList()
        val detailEp = plugin.endpoints.detail ?: return@withContext emptyList()
        val vars = mapOf("id" to itemId, "code" to item.code)
        val (usedBase, body) = executeWithFallback(plugin, detailEp, vars, client)
        if (plugin.mode == ExtPluginMode.HTML) {
            val pageUrl = buildEndpointUrl(usedBase, detailEp, vars)
            return@withContext ExtCatalogService.parseDetailHtml(body, item, pageUrl).item.stillUrls
        }
        parseDetailJson(plugin, detailEp, body, item, usedBase).item.stillUrls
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
            .ifBlank { actor.profileUrl.substringAfterLast('/').substringBefore('?') }
            .ifBlank { actor.name }
        val vars = mapOf(
            "id" to actorId,
            "name" to actor.name,
            "query" to actor.name,
            "page" to safePage.toString(),
            "limit" to actorEp.defaults["limit"].orEmpty().ifBlank { actorEp.pageSize.toString() },
        )
        val (usedBase, body) = executeWithFallback(plugin, actorEp, vars, client)
        if (plugin.mode == ExtPluginMode.HTML) {
            val pageUrl = buildEndpointUrl(usedBase, actorEp, vars)
            return@withContext ExtCatalogService.parseActorPageHtml(body, actor, pageUrl, safePage)
        }
        val listPage = parseListJson(plugin, actorEp, body, usedBase, safePage)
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
        if (colEp == null) {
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
            .ifBlank { collection.url.substringAfterLast('/').substringBefore('?') }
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
        val (usedBase, body) = executeWithFallback(plugin, colEp, vars, client)
        if (plugin.mode == ExtPluginMode.HTML) {
            val pageUrl = buildEndpointUrl(usedBase, colEp, vars)
            return@withContext ExtCatalogService.parseCollectionPageHtml(body, collection, pageUrl, safePage)
        }
        val listPage = parseListJson(plugin, colEp, body, usedBase, safePage)
        ExtCatalogCollectionPage(
            collection = collection,
            pageUrl = listPage.pageUrl,
            page = safePage,
            hasNext = listPage.hasNext,
            items = listPage.items,
        )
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
                val magnet = readString(obj, f.magnetUrl).trim()
                if (!MAGNET_SCHEME_REGEX.matches(magnet)) continue
                val title = readString(obj, f.magnetTitle).ifBlank { "磁力链接 ${i + 1}" }
                val isHd = readBooleanOrPositive(obj, f.magnetHd)
                val hasSub = readBooleanOrPositive(obj, f.magnetSub)
                val tags = buildList {
                    if (isHd) add("高清")
                    if (hasSub) add("中字")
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
        val hasMagnet = readBooleanOrPositive(obj, f.hasMagnet)
        val isHd = readBooleanOrPositive(obj, f.isHd)
        val is4k = readBooleanOrPositive(obj, f.is4k)
        val tags = extractStringListFromFields(obj, f.tags).take(8)
        val badge = buildList {
            if (hasSub) add("中字")
            if (is4k) add("4K") else if (isHd) add("高清")
            if (hasMagnet) add("磁力")
        }.joinToString(" · ")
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

    private suspend fun executeWithFallback(
        plugin: ExtSourcePlugin,
        endpoint: ExtPluginEndpoint,
        vars: Map<String, String>,
        client: OkHttpClient,
    ): Pair<String, String> {
        val bases = plugin.allBaseUrls
        var lastError: Exception? = null
        for ((index, base) in bases.withIndex()) {
            val target = buildEndpointUrl(base, endpoint, vars)
            val reqBuilder = Request.Builder()
                .url(target)
                .header("User-Agent", BROWSER_UA)
            if (plugin.mode == ExtPluginMode.JSON) {
                reqBuilder.header("Accept", "application/json,text/plain,*/*")
            } else {
                reqBuilder.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            }
            extraRequestHeaders(plugin).forEach { (k, v) -> reqBuilder.header(k, v) }
            try {
                val (code, body) = CancellableHttp.use(client.newCall(reqBuilder.build())) { res, job ->
                    val text = res.body?.byteStream()?.use { input ->
                        try {
                            BoundedInput.read(input, MAX_RESPONSE_BYTES) { job.ensureActive() }
                                .toString(Charsets.UTF_8)
                        } catch (_: IllegalArgumentException) {
                            error("响应内容超过 4 MB 上限")
                        }
                    }.orEmpty()
                    res.code to text
                }
                if (ResourceSearchService.isAntiBotResponse(code, body)) {
                    throw ResourceVerificationRequiredException(
                        siteName = plugin.name,
                        verifyUrl = plugin.webBaseUrl.ifBlank { target },
                        message = ResourceSearchService.ANTI_BOT_MESSAGE,
                    )
                }
                if (code == 429) error("请求过于频繁，请稍后重试")
                if (code in 500..599 && index < bases.lastIndex) {
                    lastError = IOException("HTTP $code")
                    continue
                }
                if (code !in 200..299) error("HTTP $code（${target.substringBefore('?')}）")
                return base to body
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (verify: ResourceVerificationRequiredException) {
                throw verify
            } catch (io: IOException) {
                lastError = io
                if (index == bases.lastIndex) throw io
            }
        }
        throw lastError ?: IOException("插件请求失败")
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
                is String -> if (v.equals("true", true) || v == "1") return true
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
            val arr = resolveArray(obj, path) ?: continue
            for (i in 0 until arr.length()) {
                val el = arr.opt(i) ?: continue
                val s = when (el) {
                    is String -> el.trim()
                    is JSONObject -> el.optString("name", "").trim().ifBlank { el.optString("title", "").trim() }
                    else -> ""
                }
                if (s.isNotEmpty()) out += s
            }
            if (out.isNotEmpty()) break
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
            category = listOrDefault("category", d.category),
            detailUrl = listOrDefault("detailUrl", d.detailUrl),
            tags = listOrDefault("tags", d.tags),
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
        if (key.isEmpty()) return fallback
        return map[key] ?: map[key.lowercase(Locale.ROOT)] ?: key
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
