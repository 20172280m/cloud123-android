package com.cloud123.app.data

import com.cloud123.app.BuildConfig
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.EmbyCredentialStore
import com.cloud123.app.core.EmbySavedConfig
import com.cloud123.app.core.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

data class EmbyConnectionResult(
    val serverUrl: String,
    val serverName: String,
    val serverVersion: String,
    val userId: String,
    val accessToken: String,
    val username: String = "",
)

data class EmbyLibraryView(
    val id: String,
    val name: String,
    val collectionType: String = "",
) {
    val typeLabel: String
        get() = when (collectionType.lowercase(Locale.ROOT)) {
            "movies" -> "电影"
            "tvshows" -> "剧集"
            "mixed" -> "混合"
            else -> "影视"
        }
}

data class EmbyIndexEntry(
    val id: String,
    val type: String,
    val name: String,
    val originalTitle: String = "",
    val year: Int = 0,
    val tmdbId: String = "",
    val imdbId: String = "",
) {
    val isMovie: Boolean get() = type.equals("Movie", ignoreCase = true)
    val isSeries: Boolean get() = type.equals("Series", ignoreCase = true)
}

data class EmbyMediaVersion(
    val label: String = "",
    val fileName: String = "",
    val releaseGroup: String = "",
    val resolution: String = "",
    val sourceTag: String = "",
    val videoCodec: String = "",
    val hdrTags: List<String> = emptyList(),
    val audioSummary: String = "",
    val bitrateLabel: String = "",
    val sizeBytes: Long = 0L,
    val container: String = "",
) {
    val qualityHeadline: String
        get() = listOf(resolution, sourceTag).filter { it.isNotBlank() }.joinToString(" ")

    val sizeLabel: String
        get() = EmbyApi.formatSizeBytes(sizeBytes)
}

data class EmbyMatchedItem(
    val id: String,
    val type: String,
    val name: String,
    val originalTitle: String = "",
    val year: Int = 0,
    val tmdbId: String = "",
    val imdbId: String = "",
    val versions: List<EmbyMediaVersion> = emptyList(),
    val seasonCount: Int = 0,
    val episodeCount: Int = 0,
    val seasonSummary: String = "",
) {
    val isSeries: Boolean get() = type.equals("Series", ignoreCase = true)
}

data class EmbyQuery(
    val tmdbId: String = "",
    val imdbId: String = "",
    val title: String = "",
    val originalTitle: String = "",
    val year: Int = 0,
    val mediaType: String = "",
) {
    fun cacheKey(): String = listOf(
        mediaType.trim().lowercase(Locale.ROOT),
        tmdbId.trim(),
        imdbId.trim().lowercase(Locale.ROOT),
        EmbyApi.normalizeTitle(title),
        EmbyApi.normalizeTitle(originalTitle),
        year.toString(),
    ).joinToString("|")
}

sealed interface EmbyLookupResult {
    data object NotConfigured : EmbyLookupResult
    data object Loading : EmbyLookupResult
    data object NotInLibrary : EmbyLookupResult
    data class InLibrary(val items: List<EmbyMatchedItem>) : EmbyLookupResult
    data class Error(val message: String) : EmbyLookupResult
}

/**
 * Emby REST API 客户端：
 * - 支持 API 密钥与「账号密码 (/Users/AuthenticateByName)」两种接入方式；
 * - 支持分页拉取轻量片库索引（用于资源库海报墙「在库」角标）以及详情页实时版本规格查重。
 */
object EmbyApi {
    private const val MAX_JSON_BYTES = 16L * 1024 * 1024
    private const val INDEX_PAGE_SIZE = 5000
    private const val MAX_INDEX_ITEMS = 200_000
    private const val EPISODE_SAMPLE_LIMIT = 200
    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val client by lazy {
        Http.client.newBuilder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private fun authHeader(deviceId: String): String {
        val safeDevice = deviceId.ifBlank { "cloud123-android" }.replace("\"", "")
        val version = BuildConfig.VERSION_NAME.ifBlank { "1.0.0" }.replace("\"", "")
        return """MediaBrowser Client="Cloud123", Device="Android", DeviceId="$safeDevice", Version="$version""""
    }

    private fun buildEndpoint(serverUrl: String, path: String): String {
        val base = EmbyCredentialStore.normalizeServerUrl(serverUrl)
        val normalizedPath = if (path.startsWith("/")) path else "/$path"
        return "$base$normalizedPath"
    }

    private suspend fun getJson(
        serverUrl: String,
        path: String,
        token: String?,
        deviceId: String,
    ): Pair<Int, String> {
        val builder = Request.Builder()
            .url(buildEndpoint(serverUrl, path))
            .header("Accept", "application/json")
            .header("X-Emby-Authorization", authHeader(deviceId))
            .get()
        if (!token.isNullOrBlank()) {
            builder.header("X-Emby-Token", token)
        }
        return CancellableHttp.use(client.newCall(builder.build())) { res, _ ->
            val body = res.body?.byteStream()?.use { BoundedInput.read(it, MAX_JSON_BYTES) }
                ?.toString(Charsets.UTF_8).orEmpty()
            res.code to body
        }
    }

    private suspend fun postJson(
        serverUrl: String,
        path: String,
        payload: String,
        token: String?,
        deviceId: String,
    ): Pair<Int, String> {
        val builder = Request.Builder()
            .url(buildEndpoint(serverUrl, path))
            .header("Accept", "application/json")
            .header("Content-Type", "application/json; charset=utf-8")
            .header("X-Emby-Authorization", authHeader(deviceId))
            .post(payload.toRequestBody(JSON_MEDIA))
        if (!token.isNullOrBlank()) {
            builder.header("X-Emby-Token", token)
        }
        return CancellableHttp.use(client.newCall(builder.build())) { res, _ ->
            val body = res.body?.byteStream()?.use { BoundedInput.read(it, MAX_JSON_BYTES) }
                ?.toString(Charsets.UTF_8).orEmpty()
            res.code to body
        }
    }

    /** 测试 API 密钥连接，获取服务器信息并尝试解析可用 UserId。 */
    suspend fun testApiKey(
        rawServerUrl: String,
        rawApiKey: String,
        deviceId: String = EmbyCredentialStore.loadDeviceId(),
    ): EmbyConnectionResult = withContext(Dispatchers.IO) {
        val serverUrl = EmbyCredentialStore.normalizeServerUrl(rawServerUrl)
        val apiKey = rawApiKey.trim()
        require(serverUrl.isNotBlank()) { "请输入 Emby 服务器地址" }
        require(apiKey.isNotBlank()) { "请输入 Emby API 密钥" }

        val (infoCode, infoRaw) = getJson(serverUrl, "/System/Info", apiKey, deviceId)
        if (infoCode == 401 || infoCode == 403) {
            throw IllegalStateException("API 密钥无效或权限不足（HTTP $infoCode）")
        }
        if (infoCode !in 200..299) {
            throw IllegalStateException("无法连接 Emby 服务器（HTTP $infoCode）")
        }
        val (serverName, serverVersion) = parseServerInfo(infoRaw)

        val userId = runCatching {
            val (uCode, uRaw) = getJson(serverUrl, "/Users", apiKey, deviceId)
            if (uCode in 200..299) parsePreferredUserId(uRaw) else ""
        }.getOrDefault("")

        EmbyConnectionResult(
            serverUrl = serverUrl,
            serverName = serverName.ifBlank { "Emby 服务器" },
            serverVersion = serverVersion,
            userId = userId,
            accessToken = apiKey,
        )
    }

    /** 使用用户名与密码登录 Emby，换取 AccessToken 与 UserId（适配自建服与共享服）。 */
    suspend fun authenticateByName(
        rawServerUrl: String,
        rawUsername: String,
        password: String,
        deviceId: String = EmbyCredentialStore.loadDeviceId(),
    ): EmbyConnectionResult = withContext(Dispatchers.IO) {
        val serverUrl = EmbyCredentialStore.normalizeServerUrl(rawServerUrl)
        val username = rawUsername.trim()
        require(serverUrl.isNotBlank()) { "请输入 Emby 服务器地址" }
        require(username.isNotBlank()) { "请输入用户名" }

        val payload = buildJsonObject {
            put("Username", username)
            put("Pw", password)
        }.toString()
        val (code, raw) = postJson(serverUrl, "/Users/AuthenticateByName", payload, null, deviceId)
        if (code == 401 || code == 403) {
            throw IllegalStateException("用户名或密码错误（HTTP $code）")
        }
        if (code !in 200..299) {
            throw IllegalStateException("Emby 登录失败（HTTP $code）")
        }
        val parsed = parseAuthenticateResponse(raw)
            ?: throw IllegalStateException("Emby 登录响应异常，未返回有效令牌")

        val infoPair = runCatching {
            val (iCode, iRaw) = getJson(serverUrl, "/System/Info/Public", parsed.accessToken, deviceId)
            if (iCode in 200..299) parseServerInfo(iRaw) else ("" to "")
        }.getOrDefault("" to "")

        EmbyConnectionResult(
            serverUrl = serverUrl,
            serverName = infoPair.first.ifBlank { "Emby 服务器" },
            serverVersion = infoPair.second,
            userId = parsed.userId,
            accessToken = parsed.accessToken,
            username = parsed.username.ifBlank { username },
        )
    }

    /** 获取 Emby 当前账号可见的影视媒体库列表（优先 /Users/{id}/Views，回退 /Library/VirtualFolders）。 */
    suspend fun fetchLibraryViews(config: EmbySavedConfig): List<EmbyLibraryView> = withContext(Dispatchers.IO) {
        if (config.userId.isNotBlank()) {
            val (code, raw) = getJson(
                config.serverUrl,
                "/Users/${config.userId}/Views?EnableImages=false&EnableUserData=false",
                config.token,
                config.deviceId,
            )
            if (code == 401 || code == 403) {
                throw IllegalStateException("Emby 授权已失效，请在设置中重新验证")
            }
            if (code in 200..299) {
                return@withContext parseLibraryViews(raw)
            }
        }
        val (vfCode, vfRaw) = getJson(
            config.serverUrl,
            "/Library/VirtualFolders",
            config.token,
            config.deviceId,
        )
        if (vfCode == 401 || vfCode == 403) {
            throw IllegalStateException("Emby 授权已失效，请在设置中重新验证")
        }
        if (vfCode !in 200..299) {
            throw IllegalStateException("获取媒体库列表失败（HTTP $vfCode）")
        }
        parseVirtualFolders(vfRaw)
    }

    /** 分页拉取 Emby 电影与剧集轻量索引；若配置了 selectedLibraryIds 则仅索引指定媒体库并按 id 去重。 */
    suspend fun fetchLibraryIndex(config: EmbySavedConfig): List<EmbyIndexEntry> = withContext(Dispatchers.IO) {
        val basePath = if (config.userId.isNotBlank()) "/Users/${config.userId}/Items" else "/Items"
        val results = mutableListOf<EmbyIndexEntry>()
        val seenIds = HashSet<String>()
        val targetParents = config.selectedLibraryIds
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .ifEmpty { listOf("") }

        for (parentId in targetParents) {
            if (results.size >= MAX_INDEX_ITEMS) break
            val parentParam = if (parentId.isNotEmpty()) {
                "&ParentId=${URLEncoder.encode(parentId, "UTF-8")}"
            } else {
                ""
            }
            var startIndex = 0
            while (results.size < MAX_INDEX_ITEMS) {
                val path = "$basePath?Recursive=true$parentParam" +
                    "&IncludeItemTypes=Movie,Series" +
                    "&Fields=ProviderIds,OriginalTitle,ProductionYear" +
                    "&EnableImages=false&EnableUserData=false" +
                    "&StartIndex=$startIndex&Limit=$INDEX_PAGE_SIZE"
                val (code, raw) = getJson(config.serverUrl, path, config.token, config.deviceId)
                if (code == 401 || code == 403) {
                    throw IllegalStateException("Emby 授权已失效，请在设置中重新验证")
                }
                if (code == 404 && parentId.isNotEmpty()) {
                    // 已选媒体库若在服务器端被移除，跳过继续同步其余库
                    break
                }
                if (code !in 200..299) {
                    throw IllegalStateException("同步 Emby 片库失败（HTTP $code）")
                }
                val (pageItems, totalCount) = parseIndexPage(raw)
                if (pageItems.isEmpty()) break
                for (item in pageItems) {
                    if (results.size >= MAX_INDEX_ITEMS) break
                    if (seenIds.add(item.id)) results += item
                }
                startIndex += pageItems.size
                if (totalCount in 1..startIndex || pageItems.size < INDEX_PAGE_SIZE) break
            }
        }
        results
    }

    /** 实时查询某部影片/剧集在 Emby 中的在库版本（优先 TMDB/IMDb 精确匹配，回退标题+年份匹配）。 */
    suspend fun lookupMedia(config: EmbySavedConfig, query: EmbyQuery): EmbyLookupResult = withContext(Dispatchers.IO) {
        val cleanTmdb = normalizeTmdbId(query.tmdbId)
        val cleanImdb = normalizeImdbId(query.imdbId)
        val basePath = if (config.userId.isNotBlank()) "/Users/${config.userId}/Items" else "/Items"
        val itemTypes = resolveIncludeItemTypes(query.mediaType)
        val detailFields = "ProviderIds,MediaSources,MediaStreams,Path,OriginalTitle,ProductionYear,ChildCount,RecursiveItemCount"

        val matchedRaw = mutableListOf<JsonObject>()
        val seenIds = HashSet<String>()

        // 1. 优先用 ProviderIds（TMDB / IMDb）精确查询
        val providerTokens = buildList {
            if (cleanTmdb.isNotBlank()) add("tmdb.$cleanTmdb")
            if (cleanImdb.isNotBlank()) add("imdb.$cleanImdb")
        }
        if (providerTokens.isNotEmpty()) {
            val encoded = URLEncoder.encode(providerTokens.joinToString(","), "UTF-8")
            val path = "$basePath?Recursive=true" +
                "&IncludeItemTypes=$itemTypes" +
                "&AnyProviderIdEquals=$encoded" +
                "&Fields=$detailFields" +
                "&EnableImages=false&EnableUserData=false&Limit=20"
            val (code, raw) = getJson(config.serverUrl, path, config.token, config.deviceId)
            if (code == 401 || code == 403) {
                return@withContext EmbyLookupResult.Error("Emby 授权已失效，请重新配置")
            }
            if (code !in 200..299) {
                return@withContext EmbyLookupResult.Error("连接失败（HTTP $code）")
            }
            parseItemsArray(raw).forEach { obj ->
                if (matchesProviderOrTitle(obj, query, strictProviderOnly = true)) {
                    val id = obj.str("Id")
                    if (id.isNotBlank() && seenIds.add(id)) matchedRaw += obj
                }
            }
        }

        // 2. 若无 ProviderId 或未命中，按标题关键词检索并严格核对片名与年份
        if (matchedRaw.isEmpty()) {
            val searchTerms = listOf(query.title.trim(), query.originalTitle.trim())
                .filter { it.isNotBlank() }
                .distinctBy { normalizeTitle(it) }
            for (term in searchTerms) {
                val encodedTerm = URLEncoder.encode(term, "UTF-8")
                val path = "$basePath?Recursive=true" +
                    "&IncludeItemTypes=$itemTypes" +
                    "&SearchTerm=$encodedTerm" +
                    "&Fields=$detailFields" +
                    "&EnableImages=false&EnableUserData=false&Limit=25"
                val (code, raw) = getJson(config.serverUrl, path, config.token, config.deviceId)
                if (code == 401 || code == 403) {
                    return@withContext EmbyLookupResult.Error("Emby 授权已失效，请重新配置")
                }
                if (code !in 200..299) {
                    return@withContext EmbyLookupResult.Error("连接失败（HTTP $code）")
                }
                parseItemsArray(raw).forEach { obj ->
                    if (matchesProviderOrTitle(obj, query, strictProviderOnly = false)) {
                        val id = obj.str("Id")
                        if (id.isNotBlank() && seenIds.add(id)) matchedRaw += obj
                    }
                }
                if (matchedRaw.isNotEmpty()) break
            }
        }

        if (matchedRaw.isEmpty()) {
            return@withContext EmbyLookupResult.NotInLibrary
        }

        val items = matchedRaw.map { obj ->
            val baseItem = parseMatchedItemBase(obj)
            if (baseItem.isSeries) {
                enrichSeriesDetails(config, baseItem)
            } else {
                baseItem
            }
        }
        EmbyLookupResult.InLibrary(items)
    }

    private suspend fun enrichSeriesDetails(config: EmbySavedConfig, series: EmbyMatchedItem): EmbyMatchedItem {
        val basePath = if (config.userId.isNotBlank()) "/Users/${config.userId}/Items" else "/Items"
        val encodedId = URLEncoder.encode(series.id, "UTF-8")
        val epPath = "$basePath?ParentId=$encodedId" +
            "&Recursive=true&IncludeItemTypes=Episode" +
            "&Fields=MediaSources,MediaStreams,Path" +
            "&EnableImages=false&EnableUserData=false&Limit=$EPISODE_SAMPLE_LIMIT"
        val epPair = runCatching { getJson(config.serverUrl, epPath, config.token, config.deviceId) }.getOrNull()
        val withEpisodes = if (epPair != null && epPair.first in 200..299) {
            parseSeriesEpisodesSummary(series, epPair.second)
        } else {
            series
        }
        // 当剧集超过 200 集（如长篇番剧）时，拉取 /Shows/{id}/Seasons 以获得准确的全部季与每季集数
        val needExactSeasons = withEpisodes.episodeCount > EPISODE_SAMPLE_LIMIT || withEpisodes.seasonSummary.isBlank()
        if (!needExactSeasons) return withEpisodes
        val userQuery = if (config.userId.isNotBlank()) "UserId=${URLEncoder.encode(config.userId, "UTF-8")}&" else ""
        val seasonsPath = "/Shows/$encodedId/Seasons?${userQuery}Fields=RecursiveItemCount&EnableImages=false&EnableUserData=false"
        val seasonPair = runCatching { getJson(config.serverUrl, seasonsPath, config.token, config.deviceId) }.getOrNull()
        return if (seasonPair != null && seasonPair.first in 200..299) {
            applySeasonsSummary(withEpisodes, seasonPair.second)
        } else {
            withEpisodes
        }
    }

    // ---- JSON 解析与纯函数工具（可直接做单元测试） ----

    internal fun parseServerInfo(raw: String): Pair<String, String> {
        val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return "" to ""
        return obj.str("ServerName") to obj.str("Version")
    }

    internal fun parsePreferredUserId(raw: String): String {
        val arr = runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return ""
        val users = arr.mapNotNull { it as? JsonObject }
        val activeUsers = users.filter { user ->
            val policy = user["Policy"] as? JsonObject
            policy?.bool("IsDisabled") != true
        }
        val pool = activeUsers.ifEmpty { users }
        val admin = pool.firstOrNull { user ->
            (user["Policy"] as? JsonObject)?.bool("IsAdministrator") == true
        }
        return (admin ?: pool.firstOrNull())?.str("Id").orEmpty()
    }

    internal data class ParsedAuth(val accessToken: String, val userId: String, val username: String)

    internal fun parseAuthenticateResponse(raw: String): ParsedAuth? {
        val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return null
        val token = obj.str("AccessToken")
        if (token.isBlank()) return null
        val userObj = obj["User"] as? JsonObject
        val userId = userObj?.str("Id").orEmpty()
        val username = userObj?.str("Name").orEmpty()
        return ParsedAuth(accessToken = token, userId = userId, username = username)
    }

    private val ignoredCollectionTypes = setOf(
        "music", "audiobooks", "books", "photos", "livetv", "playlists", "boxsets", "folders", "trailers",
    )

    internal fun parseLibraryViews(raw: String): List<EmbyLibraryView> {
        val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
        val arr = obj["Items"] as? JsonArray ?: return emptyList()
        return parseViewObjects(arr, idKey = "Id")
    }

    internal fun parseVirtualFolders(raw: String): List<EmbyLibraryView> {
        val arr = runCatching { json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
        return parseViewObjects(arr, idKey = "ItemId")
    }

    private fun parseViewObjects(arr: JsonArray, idKey: String): List<EmbyLibraryView> {
        val seen = HashSet<String>()
        return arr.mapNotNull { el ->
            val item = el as? JsonObject ?: return@mapNotNull null
            val id = item.str(idKey).trim()
            val name = item.str("Name").trim()
            val collectionType = item.str("CollectionType").trim()
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            if (collectionType.lowercase(Locale.ROOT) in ignoredCollectionTypes) return@mapNotNull null
            if (!seen.add(id)) return@mapNotNull null
            EmbyLibraryView(id = id, name = name, collectionType = collectionType)
        }
    }

    internal fun parseIndexPage(raw: String): Pair<List<EmbyIndexEntry>, Int> {
        val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: return emptyList<EmbyIndexEntry>() to 0
        val total = obj.int("TotalRecordCount")
        val arr = obj["Items"] as? JsonArray ?: return emptyList<EmbyIndexEntry>() to total
        val entries = arr.mapNotNull { el ->
            val item = el as? JsonObject ?: return@mapNotNull null
            val id = item.str("Id")
            val name = item.str("Name")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            val (tmdb, imdb) = extractProviderIds(item)
            EmbyIndexEntry(
                id = id,
                type = item.str("Type").ifBlank { "Movie" },
                name = name,
                originalTitle = item.str("OriginalTitle"),
                year = item.int("ProductionYear"),
                tmdbId = tmdb,
                imdbId = imdb,
            )
        }
        return entries to total
    }

    private fun parseItemsArray(raw: String): List<JsonObject> {
        val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
        val arr = obj["Items"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { it as? JsonObject }
    }

    internal fun parseMatchedItemBase(obj: JsonObject): EmbyMatchedItem {
        val (tmdb, imdb) = extractProviderIds(obj)
        val type = obj.str("Type").ifBlank { "Movie" }
        val sources = (obj["MediaSources"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val versions = if (sources.isNotEmpty()) {
            sources.map { parseMediaSource(it) }
        } else if (!type.equals("Series", ignoreCase = true)) {
            val streams = (obj["MediaStreams"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val path = obj.str("Path")
            if (streams.isNotEmpty() || path.isNotBlank()) {
                listOf(parseStreamsIntoVersion(streams, path = path, sourceName = obj.str("Name"), sizeBytes = 0L, bitrate = 0L, container = obj.str("Container")))
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }

        val childCount = obj.int("ChildCount")
        val recursiveCount = obj.int("RecursiveItemCount")
        return EmbyMatchedItem(
            id = obj.str("Id"),
            type = type,
            name = obj.str("Name"),
            originalTitle = obj.str("OriginalTitle"),
            year = obj.int("ProductionYear"),
            tmdbId = tmdb,
            imdbId = imdb,
            versions = versions,
            seasonCount = if (type.equals("Series", ignoreCase = true)) childCount else 0,
            episodeCount = if (type.equals("Series", ignoreCase = true)) recursiveCount else 0,
        )
    }

    internal fun parseSeriesEpisodesSummary(series: EmbyMatchedItem, rawEpisodesJson: String): EmbyMatchedItem {
        val obj = runCatching { json.parseToJsonElement(rawEpisodesJson) as? JsonObject }.getOrNull() ?: return series
        val totalEpisodes = obj.int("TotalRecordCount").takeIf { it > 0 } ?: series.episodeCount
        val episodes = (obj["Items"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        if (episodes.isEmpty()) {
            return series.copy(episodeCount = totalEpisodes)
        }

        val seasonEpisodeCounts = linkedMapOf<Int, Int>()
        val sampledVersions = mutableListOf<EmbyMediaVersion>()
        val seenSignatures = HashSet<String>()

        for (ep in episodes) {
            val seasonNum = ep.int("ParentIndexNumber")
            if (seasonNum >= 0) {
                seasonEpisodeCounts[seasonNum] = (seasonEpisodeCounts[seasonNum] ?: 0) + 1
            }
            val sources = (ep["MediaSources"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val version = when {
                sources.isNotEmpty() -> parseMediaSource(sources.first())
                else -> {
                    val streams = (ep["MediaStreams"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
                    if (streams.isNotEmpty() || ep.str("Path").isNotBlank()) {
                        parseStreamsIntoVersion(streams, path = ep.str("Path"), sourceName = ep.str("Name"), sizeBytes = 0L, bitrate = 0L, container = "")
                    } else null
                }
            }
            if (version != null && sampledVersions.size < 3) {
                val sig = "${version.resolution}|${version.sourceTag}|${version.hdrTags.joinToString(",")}|${version.videoCodec}|${version.releaseGroup}"
                if (seenSignatures.add(sig)) {
                    sampledVersions += version
                }
            }
        }

        val regularSeasons = seasonEpisodeCounts.filterKeys { it > 0 }.toSortedMap()
        val computedSeasonCount = when {
            regularSeasons.isNotEmpty() -> maxOf(series.seasonCount, regularSeasons.size)
            seasonEpisodeCounts.isNotEmpty() -> maxOf(series.seasonCount, seasonEpisodeCounts.size)
            else -> series.seasonCount
        }
        val finalEpisodeCount = maxOf(totalEpisodes, episodes.size)
        val isTruncatedSample = finalEpisodeCount > EPISODE_SAMPLE_LIMIT && finalEpisodeCount > episodes.size
        val summary = when {
            isTruncatedSample || regularSeasons.isEmpty() -> ""
            regularSeasons.size <= 3 -> regularSeasons.entries.joinToString(" · ") { (s, count) ->
                "S%02d (%d集)".format(Locale.ROOT, s, count)
            }
            else -> "S%02d–S%02d".format(Locale.ROOT, regularSeasons.firstKey(), regularSeasons.lastKey())
        }

        return series.copy(
            seasonCount = computedSeasonCount,
            episodeCount = finalEpisodeCount,
            seasonSummary = summary,
            versions = sampledVersions.ifEmpty { series.versions },
        )
    }

    internal fun applySeasonsSummary(series: EmbyMatchedItem, rawSeasonsJson: String): EmbyMatchedItem {
        val obj = runCatching { json.parseToJsonElement(rawSeasonsJson) as? JsonObject }.getOrNull() ?: return series
        val items = (obj["Items"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        if (items.isEmpty()) return series
        val regularSeasons = linkedMapOf<Int, Int>()
        for (season in items) {
            val num = season.int("IndexNumber")
            val count = season.int("RecursiveItemCount").takeIf { it > 0 } ?: season.int("ChildCount")
            if (num > 0 && count > 0) {
                regularSeasons[num] = (regularSeasons[num] ?: 0) + count
            }
        }
        if (regularSeasons.isEmpty()) return series
        val sorted = regularSeasons.toSortedMap()
        val summary = if (sorted.size <= 3) {
            sorted.entries.joinToString(" · ") { (s, count) ->
                "S%02d (%d集)".format(Locale.ROOT, s, count)
            }
        } else {
            "S%02d–S%02d".format(Locale.ROOT, sorted.firstKey(), sorted.lastKey())
        }
        val summedRegular = sorted.values.sum()
        return series.copy(
            seasonCount = maxOf(series.seasonCount, sorted.size),
            episodeCount = maxOf(series.episodeCount, summedRegular),
            seasonSummary = summary,
        )
    }

    internal fun parseMediaSource(source: JsonObject): EmbyMediaVersion {
        val streams = (source["MediaStreams"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        return parseStreamsIntoVersion(
            streams = streams,
            path = source.str("Path"),
            sourceName = source.str("Name"),
            sizeBytes = source.long("Size"),
            bitrate = source.long("Bitrate"),
            container = source.str("Container"),
        )
    }

    private val dvTokenRegex = Regex("""(?:^|[.\s_\-])DV(?:[.\s_\-]|$)""")
    private val hdr10PlusRegex = Regex("""(?i)hdr\s*10\s*(?:\+|plus)""")
    private val hdr10Regex = Regex("""(?i)hdr\s*10\b""")
    private val hdrWordRegex = Regex("""(?i)(?:^|[.\s_\-])HDR(?:[.\s_\-]|$)""")
    private val hlgWordRegex = Regex("""(?i)(?:^|[.\s_\-])HLG(?:[.\s_\-]|$)""")

    internal fun parseStreamsIntoVersion(
        streams: List<JsonObject>,
        path: String,
        sourceName: String,
        sizeBytes: Long,
        bitrate: Long,
        container: String,
    ): EmbyMediaVersion {
        val fileName = path.substringAfterLast('/').substringAfterLast('\\').trim().ifBlank { sourceName.trim() }
        val videoStream = streams.firstOrNull { it.str("Type").equals("Video", ignoreCase = true) }
        val audioStreams = streams.filter { it.str("Type").equals("Audio", ignoreCase = true) }

        val width = videoStream?.int("Width") ?: 0
        val height = videoStream?.int("Height") ?: 0
        val resolution = detectResolution(width, height, "$fileName $sourceName")
        val sourceTag = detectSourceTag("$fileName $sourceName")
        val videoCodec = normalizeVideoCodec(videoStream?.str("Codec").orEmpty(), "$fileName $sourceName")

        val videoRange = videoStream?.str("VideoRange").orEmpty()
        val videoRangeType = listOf(
            videoStream?.str("VideoRangeType").orEmpty(),
            videoStream?.str("ExtendedVideoType").orEmpty(),
            videoStream?.str("ExtendedVideoSubType").orEmpty(),
        ).filter { it.isNotBlank() && !it.equals("None", ignoreCase = true) }.joinToString(" ")
        val videoDisplay = videoStream?.str("DisplayTitle").orEmpty()
        val hdrTags = detectHdrTags(
            videoRange = videoRange,
            videoRangeType = videoRangeType,
            videoDisplayTitle = videoDisplay,
            fileName = "$fileName $sourceName",
        )

        val audioSummary = summarizePrimaryAudio(audioStreams, "$fileName $sourceName")
        val bitrateLabel = if (bitrate > 0L) {
            val mbps = bitrate / 1_000_000.0
            if (mbps >= 1.0) "%.1f Mbps".format(Locale.ROOT, mbps) else "${bitrate / 1000} kbps"
        } else {
            ""
        }
        val releaseGroup = MediaReleaseGroup.extractReleaseGroup(fileName)
        return EmbyMediaVersion(
            label = sourceName.trim(),
            fileName = fileName,
            releaseGroup = releaseGroup,
            resolution = resolution,
            sourceTag = sourceTag,
            videoCodec = videoCodec,
            hdrTags = hdrTags,
            audioSummary = audioSummary,
            bitrateLabel = bitrateLabel,
            sizeBytes = sizeBytes,
            container = container.uppercase(Locale.ROOT),
        )
    }

    internal fun detectResolution(width: Int, height: Int, fallbackText: String): String {
        if (width > 0 || height > 0) {
            return when {
                width >= 3200 || height >= 1800 -> "2160p"
                width >= 1800 || height >= 900 -> "1080p"
                width >= 1200 || height >= 650 -> "720p"
                height in 400..649 -> "${height}p"
                height > 0 -> "${height}p"
                else -> ""
            }
        }
        val lower = fallbackText.lowercase(Locale.ROOT)
        return when {
            lower.contains("2160p") || lower.contains("4k") || lower.contains("uhd") -> "2160p"
            lower.contains("1080p") || lower.contains("1080i") -> "1080p"
            lower.contains("720p") -> "720p"
            lower.contains("576p") -> "576p"
            lower.contains("480p") -> "480p"
            else -> ""
        }
    }

    internal fun detectSourceTag(text: String): String {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("remux") -> "Remux"
            lower.contains("bluray") || lower.contains("blu-ray") || lower.contains("bdmv") -> "BluRay"
            lower.contains("web-dl") || lower.contains("webdl") -> "WEB-DL"
            lower.contains("webrip") -> "WEBRip"
            lower.contains("bdrip") -> "BDRip"
            lower.contains("hdtv") -> "HDTV"
            else -> ""
        }
    }

    internal fun normalizeVideoCodec(codec: String, fallbackText: String): String {
        val c = codec.trim().lowercase(Locale.ROOT)
        return when {
            c == "hevc" || c == "h265" || c == "x265" -> "HEVC"
            c == "h264" || c == "avc" || c == "x264" -> "H.264"
            c == "av1" -> "AV1"
            c == "vp9" -> "VP9"
            c == "vc1" -> "VC-1"
            c == "mpeg2video" -> "MPEG2"
            c.isNotBlank() -> c.uppercase(Locale.ROOT)
            fallbackText.contains("HEVC", ignoreCase = true) || fallbackText.contains("H265", ignoreCase = true) || fallbackText.contains("x265", ignoreCase = true) -> "HEVC"
            fallbackText.contains("H264", ignoreCase = true) || fallbackText.contains("x264", ignoreCase = true) || fallbackText.contains("AVC", ignoreCase = true) -> "H.264"
            fallbackText.contains("AV1", ignoreCase = true) -> "AV1"
            else -> ""
        }
    }

    internal fun detectHdrTags(
        videoRange: String,
        videoRangeType: String,
        videoDisplayTitle: String,
        fileName: String,
    ): List<String> {
        val combined = "$videoRange $videoRangeType $videoDisplayTitle $fileName"
        val tags = mutableListOf<String>()
        val hasDv = combined.contains("DOVI", ignoreCase = true) ||
            combined.contains("Dolby Vision", ignoreCase = true) ||
            dvTokenRegex.containsMatchIn(fileName)
        if (hasDv) tags += "杜比视界"

        val hdrTag = when {
            hdr10PlusRegex.containsMatchIn(combined) -> "HDR10+"
            hdr10Regex.containsMatchIn(combined) -> "HDR10"
            videoRange.equals("HDR", ignoreCase = true) || hdrWordRegex.containsMatchIn(combined) -> "HDR"
            hlgWordRegex.containsMatchIn(combined) -> "HLG"
            else -> ""
        }
        if (hdrTag.isNotBlank()) tags += hdrTag
        return tags
    }

    private fun normalizeChannelLayout(rawLayout: String, channels: Int): String {
        val cleaned = rawLayout.trim().lowercase(Locale.ROOT)
        return when {
            cleaned == "stereo" -> "2.0"
            cleaned == "mono" -> "1.0"
            cleaned == "8 channels" -> "7.1"
            cleaned == "6 channels" -> "5.1"
            cleaned == "2 channels" -> "2.0"
            cleaned == "1 channel" -> "1.0"
            cleaned.isNotBlank() && cleaned.any { it == '.' } -> cleaned
            channels == 8 -> "7.1"
            channels == 6 -> "5.1"
            channels == 2 -> "2.0"
            channels == 1 -> "1.0"
            else -> cleaned
        }
    }

    private fun summarizePrimaryAudio(audioStreams: List<JsonObject>, fallbackText: String): String {
        val best = audioStreams.firstOrNull { it.bool("IsDefault") }
            ?: audioStreams.maxByOrNull { it.int("Channels") }
        if (best != null) {
            val codecRaw = best.str("Codec").lowercase(Locale.ROOT)
            val profile = best.str("Profile")
            val display = best.str("DisplayTitle")
            val title = best.str("Title")
            val combined = "$profile $display $title"
            // Emby 4.x 的 MediaStreams 音轨字段常不含 Atmos/DTS:X，对支持对象音频的编码回退检测文件名
            val objectAudioCapable = codecRaw == "truehd" || codecRaw == "eac3" || codecRaw == "ddp" || codecRaw == "dts"
            val codecLabel = when {
                combined.contains("Atmos", ignoreCase = true) ||
                    (objectAudioCapable && fallbackText.contains("Atmos", ignoreCase = true)) -> "全景声"
                combined.contains("DTS:X", ignoreCase = true) ||
                    (codecRaw == "dts" && (fallbackText.contains("DTS:X", ignoreCase = true) || fallbackText.contains("DTS-X", ignoreCase = true))) -> "DTS:X"
                combined.contains("DTS-HD MA", ignoreCase = true) || profile.equals("DTS-HD MA", ignoreCase = true) -> "DTS-HD MA"
                codecRaw == "truehd" -> "TrueHD"
                codecRaw == "eac3" || codecRaw == "ddp" -> "DDP"
                codecRaw == "ac3" -> "AC3"
                codecRaw == "dts" -> if (profile.contains("HD", ignoreCase = true)) "DTS-HD" else "DTS"
                codecRaw == "flac" -> "FLAC"
                codecRaw == "aac" -> "AAC"
                codecRaw == "opus" -> "Opus"
                codecRaw.startsWith("pcm") || codecRaw == "lpcm" -> "LPCM"
                codecRaw == "mp2" || codecRaw == "mp3" -> codecRaw.uppercase(Locale.ROOT)
                codecRaw.isNotBlank() -> codecRaw.uppercase(Locale.ROOT)
                else -> ""
            }
            val layout = normalizeChannelLayout(best.str("ChannelLayout"), best.int("Channels"))
            return listOf(codecLabel, layout).filter { it.isNotBlank() }.joinToString(" ")
        }
        return when {
            fallbackText.contains("Atmos", ignoreCase = true) -> "全景声"
            fallbackText.contains("DTS-HD MA", ignoreCase = true) -> "DTS-HD MA"
            fallbackText.contains("TrueHD", ignoreCase = true) -> "TrueHD"
            else -> ""
        }
    }

    internal fun formatSizeBytes(bytes: Long): String {
        if (bytes <= 0L) return ""
        val gib = 1024.0 * 1024.0 * 1024.0
        val mib = 1024.0 * 1024.0
        return when {
            bytes >= gib -> "%.2f GiB".format(Locale.ROOT, bytes / gib)
            bytes >= mib -> "%.0f MiB".format(Locale.ROOT, bytes / mib)
            else -> "${bytes / 1024} KiB"
        }
    }

    internal fun resolveIncludeItemTypes(mediaType: String): String = when (mediaType.trim().lowercase(Locale.ROOT)) {
        "movie" -> "Movie"
        "tv", "series", "anime" -> "Series"
        else -> "Movie,Series"
    }

    internal fun matchesProviderOrTitle(
        obj: JsonObject,
        query: EmbyQuery,
        strictProviderOnly: Boolean,
    ): Boolean {
        val type = obj.str("Type")
        if (!isCompatibleMediaType(type, query.mediaType)) return false

        val (itemTmdb, itemImdb) = extractProviderIds(obj)
        val qTmdb = normalizeTmdbId(query.tmdbId)
        val qImdb = normalizeImdbId(query.imdbId)
        if (qTmdb.isNotBlank() && itemTmdb.isNotBlank() && qTmdb == itemTmdb) return true
        if (qImdb.isNotBlank() && itemImdb.isNotBlank() && qImdb == itemImdb) return true
        if (strictProviderOnly) return false

        val itemYear = obj.int("ProductionYear")
        if (query.year > 0 && itemYear > 0 && abs(query.year - itemYear) > 1) return false

        val queryTitles = listOf(query.title, query.originalTitle)
            .map { normalizeTitle(it) }
            .filter { it.isNotBlank() }
        if (queryTitles.isEmpty()) return false

        val itemTitles = listOf(obj.str("Name"), obj.str("OriginalTitle"))
            .map { normalizeTitle(it) }
            .filter { it.isNotBlank() }
        return itemTitles.any { it in queryTitles }
    }

    internal fun isCompatibleMediaType(embyType: String, queryMediaType: String): Boolean {
        val q = queryMediaType.trim().lowercase(Locale.ROOT)
        if (q.isBlank()) return true
        return when (q) {
            "movie" -> embyType.equals("Movie", ignoreCase = true)
            "tv", "series", "anime" -> embyType.equals("Series", ignoreCase = true)
            else -> true
        }
    }

    internal fun extractProviderIds(obj: JsonObject): Pair<String, String> {
        val pids = obj["ProviderIds"] as? JsonObject ?: return "" to ""
        var tmdb = ""
        var imdb = ""
        for ((k, v) in pids) {
            val value = (v as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
            if (value.isBlank()) continue
            when {
                k.equals("Tmdb", ignoreCase = true) -> tmdb = normalizeTmdbId(value)
                k.equals("Imdb", ignoreCase = true) -> imdb = normalizeImdbId(value)
            }
        }
        return tmdb to imdb
    }

    internal fun normalizeTmdbId(raw: String): String =
        raw.trim().filter { it.isDigit() }

    internal fun normalizeImdbId(raw: String): String {
        val cleaned = raw.trim().lowercase(Locale.ROOT)
        return if (cleaned.startsWith("tt") && cleaned.length > 2) cleaned else ""
    }

    private val titlePunctRegex = Regex("""[\s\-_:：·•.,，。!！?？'"“”‘’()（）\[\]【】/\\]+""")

    /** 归一化片名（小写、去标点与空白），用于片库本地索引和回退标题查重。 */
    internal fun normalizeTitle(raw: String): String =
        titlePunctRegex.replace(raw.trim().lowercase(Locale.ROOT), "")

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.int(key: String): Int =
        (this[key] as? JsonPrimitive)?.intOrNull ?: (this[key] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 0

    private fun JsonObject.long(key: String): Long =
        (this[key] as? JsonPrimitive)?.longOrNull ?: (this[key] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L

    private fun JsonObject.bool(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
}
