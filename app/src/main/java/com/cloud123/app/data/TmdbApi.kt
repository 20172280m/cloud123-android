package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import com.cloud123.app.core.CancellableHttp
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Movie returns `titles`, while TV returns `results`, under alternative_titles. */
internal fun parseAlternativeTitles(root: JsonObject): List<String> {
    val alternatives = root["alternative_titles"] as? JsonObject ?: return emptyList()
    return sequenceOf(alternatives["titles"], alternatives["results"])
        .filterIsInstance<JsonArray>()
        .flatMap { array -> array.asSequence() }
        .mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            ((item["title"] ?: item["name"]) as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf(String::isNotBlank)
        }
        .distinct()
        .toList()
}

/**
 * TMDB v3 检索：只做「按名称/年份找条目」。
 * 整理页用它给媒体库条目补 tmdb id 与标准标题，命名口径与鸿蒙 `{名称} ({年份}) {tmdb-编号}` 一致。
 */
class TmdbApi(private val http: OkHttpClient = defaultClient) {
    private val json = Json { ignoreUnknownKeys = true }

    data class Match(
        val id: Int,
        val title: String,
        val originalTitle: String,
        val year: String,
        val mediaType: String, // movie / tv
        val popularity: Double,
        val posterPath: String = "",
        val genreIds: String = "",
        val originalLanguage: String = "",
        val originCountry: String = "",
    )

    data class Season(
        val number: Int,
        val name: String,
        val episodeCount: Int,
        val airDate: String,
    )

    /** 详情页用的完整条目：海报墙、简介、评分、类型与合集。 */
    data class Details(
        val id: Int,
        val title: String,
        val originalTitle: String,
        val year: String,
        val mediaType: String,
        /** TMDB en-US 标题；中文标题与技术字段命名时用英文标题优先。 */
        val englishTitle: String = "",
        val posterPath: String,
        val backdropPath: String,
        val overview: String,
        val rating: Double,
        val genres: String,
        val genreIds: String = "",
        val originalLanguage: String = "",
        val originCountries: String = "",
        val productionCountries: String = "",
        val runtimeMinutes: Int,
        val seasonCount: Int,
        val collectionName: String,
        val seasons: List<Season> = emptyList(),
        /** TMDB alternative titles returned only when a caller requests them. */
        val alternativeTitles: List<String> = emptyList(),
        val status: String = "",
        val director: String = "",
        val cast: String = "",
    )

    suspend fun search(
        apiKey: String,
        query: String,
        year: String?,
        mediaType: String,
        language: String = "zh-CN",
    ): List<Match> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank()) throw ApiException("请先填写 TMDB API Key")
            if (query.isBlank()) return@withContext emptyList()
            val root = request(apiKey, "/search/$mediaType") { builder ->
                builder.addQueryParameter("language", language)
                    .addQueryParameter("include_adult", "false")
                    .addQueryParameter("query", query)
                if (!year.isNullOrBlank()) {
                    builder.addQueryParameter(if (mediaType == "movie") "year" else "first_air_date_year", year)
                }
            }
            val results = root["results"]?.jsonArray ?: return@withContext emptyList()
            results.mapNotNull { element ->
                val obj = element.jsonObject
                val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                val title = obj["title"]?.jsonPrimitive?.contentOrNull
                    ?: obj["name"]?.jsonPrimitive?.contentOrNull
                    ?: return@mapNotNull null
                val original = obj["original_title"]?.jsonPrimitive?.contentOrNull
                    ?: obj["original_name"]?.jsonPrimitive?.contentOrNull
                    ?: title
                val date = obj["release_date"]?.jsonPrimitive?.contentOrNull
                    ?: obj["first_air_date"]?.jsonPrimitive?.contentOrNull
                    ?: ""
                Match(
                    id = id,
                    title = title,
                    originalTitle = original,
                    year = date.take(4),
                    mediaType = mediaType,
                    popularity = obj["popularity"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    posterPath = obj["poster_path"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    genreIds = (obj["genre_ids"] as? JsonArray).orEmpty()
                        .mapNotNull { it.jsonPrimitive.intOrNull }.joinToString(","),
                    originalLanguage = obj["original_language"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    originCountry = (obj["origin_country"] as? JsonArray).orEmpty()
                        .mapNotNull { it.jsonPrimitive.contentOrNull }.joinToString(","),
                )
            }
        }

    /** 详情：海报墙与详情页需要背景图、简介、评分、类型、时长、季数与合集名。 */
    suspend fun details(
        apiKey: String,
        id: Int,
        mediaType: String,
        includeAlternativeTitles: Boolean = false,
        includeCredits: Boolean = false,
    ): Details = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || id <= 0) throw ApiException("缺少 TMDB Key 或编号")
        val appendToResponse = buildList {
            add("translations")
            if (includeAlternativeTitles) add("alternative_titles")
            if (includeCredits) add("credits")
        }.joinToString(",")
        val root = request(apiKey, "/$mediaType/$id") { builder ->
            builder.addQueryParameter("language", "zh-CN")
                .addQueryParameter("append_to_response", appendToResponse)
        }
        val title = root["title"]?.jsonPrimitive?.contentOrNull
            ?: root["name"]?.jsonPrimitive?.contentOrNull
            ?: ""
        val original = root["original_title"]?.jsonPrimitive?.contentOrNull
            ?: root["original_name"]?.jsonPrimitive?.contentOrNull
            ?: title
        val date = root["release_date"]?.jsonPrimitive?.contentOrNull
            ?: root["first_air_date"]?.jsonPrimitive?.contentOrNull
            ?: ""
        val originalLanguage = root["original_language"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val translatedEnglish = (root["translations"] as? JsonObject)
            ?.get("translations")?.jsonArray.orEmpty()
            .mapNotNull { it as? JsonObject }
            .firstOrNull { it["iso_639_1"]?.jsonPrimitive?.contentOrNull == "en" }
            ?.get("data")?.jsonObject
            ?.let { data ->
                data["title"]?.jsonPrimitive?.contentOrNull
                    ?: data["name"]?.jsonPrimitive?.contentOrNull
            }
            .orEmpty()
        // 英语原文片的 en 翻译位经常为空（TMDB 只给 original_title），回退到 original_title。
        val englishTitle = translatedEnglish.ifBlank {
            if (originalLanguage == "en") original else ""
        }
        val genreObjects = (root["genres"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val genres = genreObjects.mapNotNull { it["name"]?.jsonPrimitive?.contentOrNull }.joinToString(" / ")
        val genreIds = genreObjects.mapNotNull { it["id"]?.jsonPrimitive?.intOrNull }.joinToString(",")
        val originCountries = (root["origin_country"] as? JsonArray).orEmpty()
            .mapNotNull { it.jsonPrimitive.contentOrNull }.joinToString(",")
        val productionCountries = (root["production_countries"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.get("iso_3166_1")?.jsonPrimitive?.contentOrNull }
            .joinToString(",")
        val credits = root["credits"] as? JsonObject
        val director = (credits?.get("crew") as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .firstOrNull { it["job"]?.jsonPrimitive?.contentOrNull?.equals("Director", ignoreCase = true) == true }
            ?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
        val cast = (credits?.get("cast") as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.get("name")?.jsonPrimitive?.contentOrNull }
            .take(5)
            .joinToString("、")
        val runtime = root["runtime"]?.jsonPrimitive?.intOrNull
            ?: (root["episode_run_time"] as? JsonArray)?.firstOrNull()?.jsonPrimitive?.intOrNull
            ?: 0
        val seasons = (root["seasons"] as? JsonArray).orEmpty().mapNotNull { element ->
            val obj = element as? JsonObject ?: return@mapNotNull null
            val number = obj["season_number"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            Season(
                number = number,
                name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                episodeCount = obj["episode_count"]?.jsonPrimitive?.intOrNull ?: 0,
                airDate = obj["air_date"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            )
        }
        Details(
            id = id,
            title = title,
            originalTitle = original,
            year = date.take(4),
            mediaType = mediaType,
            englishTitle = englishTitle,
            posterPath = root["poster_path"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            backdropPath = root["backdrop_path"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            overview = root["overview"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            rating = root["vote_average"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
            genres = genres,
            genreIds = genreIds,
            originalLanguage = originalLanguage,
            originCountries = originCountries,
            productionCountries = productionCountries,
            runtimeMinutes = runtime,
            seasonCount = root["number_of_seasons"]?.jsonPrimitive?.intOrNull ?: 0,
            collectionName = (root["belongs_to_collection"] as? JsonObject)
                ?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty(),
            seasons = seasons,
            alternativeTitles = if (includeAlternativeTitles) parseAlternativeTitles(root) else emptyList(),
            status = root["status"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            director = director,
            cast = cast,
        )
    }

    /** TMDB 单集概要：集号 + 该集中文标题。 */
    data class EpisodeMeta(val episode: Int, val title: String, val airDate: String = "")

    /** 某一季的分集标题；网络失败由调用方降级为空列表。 */
    suspend fun seasonEpisodes(apiKey: String, tvId: Int, season: Int): List<EpisodeMeta> =
        withContext(Dispatchers.IO) {
            if (apiKey.isBlank() || tvId <= 0) return@withContext emptyList()
            val root = request(apiKey, "/tv/$tvId/season/$season") { builder ->
                builder.addQueryParameter("language", "zh-CN")
            }
            (root["episodes"] as? JsonArray).orEmpty().mapNotNull { element ->
                val obj = element as? JsonObject ?: return@mapNotNull null
                val number = obj["episode_number"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                EpisodeMeta(
                    number,
                    obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    obj["air_date"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                )
            }
        }

    /** 取 IMDb 编号：优先外部 ID 接口，未收录返回空串。 */    suspend fun externalImdbId(apiKey: String, id: Int, mediaType: String): String = withContext(Dispatchers.IO) {
        if (apiKey.isBlank() || id <= 0) return@withContext ""
        val root = request(apiKey, "/$mediaType/$id/external_ids")
        root["imdb_id"]?.jsonPrimitive?.contentOrNull.orEmpty()
    }

    /** 用 /configuration 做 Key 有效性检测，避免拿一条空搜索结果误判。 */
    suspend fun testKey(apiKey: String): Boolean = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext false
        try { request(apiKey, "/configuration"); true }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (_: Exception) { false }
    }

    /**
     * TMDB 官方域名在部分网络下不可达，按顺序切到 api.tmdb.org；4xx（如 Key 无效）不切换，直接报给页面。
     */
    private suspend fun request(
        apiKey: String,
        path: String,
        configure: (okhttp3.HttpUrl.Builder) -> Unit = {},
    ): JsonObject = withContext(Dispatchers.IO) {
        var lastError: IOException? = null
        for (base in bases()) {
            try {
                val url = (base + path).toHttpUrl().newBuilder()
                    .addQueryParameter("api_key", apiKey.trim())
                    .apply(configure)
                    .build()
                val request = Request.Builder().url(url).header("Accept", "application/json").build()
                return@withContext CancellableHttp.use(http.newCall(request)) { response, job ->
                    val body = response.body?.byteStream()?.use { input -> BoundedInput.read(input, 8L * 1024 * 1024) { job.ensureActive() }.toString(Charsets.UTF_8) }.orEmpty()
                    BackupValidation.depth(body, 64)
                    if (!response.isSuccessful) {
                        val message = runCatching {
                            json.parseToJsonElement(body).jsonObject["status_message"]?.jsonPrimitive?.contentOrNull
                        }.getOrNull()
                        throw ApiException(message ?: "TMDB 请求失败（${response.code}）", response.code)
                    }
                    runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
                        throw ApiException("TMDB 返回内容无法解析")
                    }
                }
            } catch (e: IOException) {
                lastError = e
            }
        }
        throw ApiException(lastError?.message ?: "TMDB 网络不可用")
    }

    companion object {
        private val BASES = listOf("https://api.tmdb.org/3", "https://api.themoviedb.org/3")

        /** 用户自定义替代源（整理设置里填），优先尝试，失败回官方域名。 */
        @Volatile var customBase: String = ""

        fun normalizeBase(raw: String): String {
            var value = raw.trim().trimEnd('/')
            if (value.isEmpty()) return ""
            if (!value.startsWith("http://") && !value.startsWith("https://")) value = "https://$value"
            if (!value.endsWith("/3")) value += "/3"
            return value
        }

        fun bases(): List<String> {
            val custom = normalizeBase(customBase)
            return if (custom.isEmpty()) BASES else listOf(custom) + BASES
        }

        /** TMDB 图片基址；空 path 返回空串，由 UI 显示占位块。 */
        fun posterUrl(path: String, size: String = "w342"): String =
            if (path.isBlank()) "" else "https://image.tmdb.org/t/p/$size${if (path.startsWith("/")) path else "/$path"}"

        val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                // 总预算：TMDB 不可达时最多等 15 秒，不能让整理页长时间停在“季策略…”。
                .callTimeout(15, TimeUnit.SECONDS)
                .build()
        }
    }
}
