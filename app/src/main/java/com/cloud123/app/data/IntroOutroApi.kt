package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.ApiException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.floor

/**
 * 在线片头片尾：文件名 → TMDB（取 IMDb 编号）→ IntroDB + TheIntroDB。
 *
 * 两家都是匿名只读服务，不注入 123 签名。片头取「片头结束秒数」，
 * 片尾取「片尾开始秒数」并按视频总时长换算成本应用使用的「距结尾秒数」。
 * 网络失败不缓存；社区未收录缓存空结果，避免反复请求。
 */
class IntroOutroApi(private val http: OkHttpClient = defaultClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = ConcurrentHashMap<String, Result>()

    data class Query(
        val kind: String, // movie / tv
        val tmdbId: Int,
        val keyword: String,
        val year: String,
        val season: Int,
        val episode: Int,
    )

    data class Result(
        val introSeconds: Int,
        val outroSeconds: Int,
        val source: String,
    )

    private data class Segments(val introSeconds: Int, val outroStartSec: Int, val source: String)

    private data class SourceOutcome(val value: Segments?, val error: Exception?)

    suspend fun lookup(apiKey: String, fileName: String, durationMs: Long): Result? {
        if (apiKey.isBlank()) throw ApiException("请先在整理设置里填写 TMDB API Key")
        val query = parseQuery(fileName)
            ?: throw ApiException("无法从文件名识别片名，暂不能在线匹配片头片尾")
        if (query.kind == "tv" && query.episode <= 0) {
            throw ApiException("文件名缺少集号，暂不能在线匹配片头片尾")
        }
        val imdbId = resolveImdbId(apiKey, query)
        val key = "$imdbId|${query.kind}|${query.season}|${query.episode}"
        cache[key]?.let { return it.takeIf { r -> r.introSeconds > 0 || r.outroSeconds > 0 } }

        val (introDb, theIntroDb) = coroutineScope {
            val a = async(Dispatchers.IO) { runSource { fetchIntroDb(imdbId, query) } }
            val b = async(Dispatchers.IO) { runSource { fetchTheIntroDb(imdbId, query) } }
            a.await() to b.await()
        }
        val first = introDb.value
        val second = theIntroDb.value
        if (first == null && second == null) {
            if (introDb.error != null && theIntroDb.error != null) {
                throw introDb.error ?: theIntroDb.error!!
            }
            val empty = Result(0, 0, "")
            cache[key] = empty
            return null
        }
        val intro = maxOf(first?.introSeconds ?: 0, second?.introSeconds ?: 0)
        val outroStart = when {
            first != null && first.outroStartSec > 0 -> first.outroStartSec
            second != null && second.outroStartSec > 0 -> second.outroStartSec
            else -> 0
        }
        val durationSec = if (durationMs > 0) durationMs / 1000.0 else 0.0
        val outro = if (durationSec > 0 && outroStart > 0 && outroStart < durationSec) {
            floor(durationSec - outroStart).toInt()
        } else 0
        val labels = listOfNotNull(
            first?.takeIf { it.introSeconds > 0 || it.outroStartSec > 0 }?.source,
            second?.takeIf { it.introSeconds > 0 || it.outroStartSec > 0 }?.source,
        ).distinct().joinToString(" + ")
        val result = Result(intro, outro, labels.ifBlank { "在线数据" })
        cache[key] = result
        return result.takeIf { it.introSeconds > 0 || it.outroSeconds > 0 }
    }

    private suspend fun resolveImdbId(apiKey: String, query: Query): String {
        var tmdbId = query.tmdbId
        if (tmdbId <= 0) {
            val matches = AppGraph.tmdb.search(apiKey, query.keyword, query.year.takeIf { it.isNotBlank() }, query.kind)
            val best = matches.maxByOrNull { match ->
                val names = listOf(match.title, match.originalTitle)
                var score = when {
                    names.any { it.equals(query.keyword, ignoreCase = true) } -> 4.0
                    names.any {
                        it.contains(query.keyword, ignoreCase = true) ||
                            query.keyword.contains(it, ignoreCase = true)
                    } -> 3.0
                    else -> 1.0
                }
                if (query.year.isNotBlank()) {
                    score += if (match.year == query.year) 3.0 else -1.0
                }
                score + match.popularity / 100000.0
            } ?: throw ApiException("TMDB 没有找到匹配的影片")
            tmdbId = best.id
        }
        val imdb = AppGraph.tmdb.externalImdbId(apiKey, tmdbId, query.kind)
        if (imdb.isBlank()) throw ApiException("TMDB 条目没有 IMDb 编号，无法查询片头片尾")
        return imdb
    }

    private fun fetchIntroDb(imdbId: String, query: Query): Segments {
        val builder = "https://api.introdb.app/segments".toHttpUrl().newBuilder()
            .addQueryParameter("imdb_id", imdbId)
        if (query.kind == "tv") {
            builder.addQueryParameter("season", (query.season.takeIf { it > 0 } ?: 1).toString())
                .addQueryParameter("episode", query.episode.toString())
        } else {
            builder.addQueryParameter("is_movie", "true")
        }
        val (code, body) = get(builder.build().toString())
        if (code == 404) return Segments(0, 0, "IntroDB")
        if (code != 200) throw ApiException("IntroDB 服务异常（HTTP $code）")
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
            throw ApiException("IntroDB 片头片尾数据解析失败")
        }
        val intro = spanEnd(root["intro"] as? JsonObject)
        val outro = spanStart(root["outro"] as? JsonObject)
        return Segments(intro, outro, "IntroDB")
    }

    private fun fetchTheIntroDb(imdbId: String, query: Query): Segments {
        val builder = "https://api.theintrodb.org/v2/media".toHttpUrl().newBuilder()
            .addQueryParameter("imdb_id", imdbId)
        if (query.kind == "tv") {
            builder.addQueryParameter("season", (query.season.takeIf { it > 0 } ?: 1).toString())
                .addQueryParameter("episode", query.episode.toString())
        } else {
            builder.addQueryParameter("type", "movie")
        }
        val (code, body) = get(builder.build().toString())
        if (code == 404) return Segments(0, 0, "TheIntroDB")
        if (code != 200) throw ApiException("TheIntroDB 服务异常（HTTP $code）")
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
            throw ApiException("TheIntroDB 片头片尾数据解析失败")
        }
        return Segments(
            (firstEndMillis(root["intro"]) / 1000).toInt(),
            (firstStartMillis(root["credits"]) / 1000).toInt(),
            "TheIntroDB",
        )
    }

    private fun get(url: String): Pair<Int, String> {
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        return try {
            http.newCall(request).execute().use { response -> response.code to response.body?.string().orEmpty() }
        } catch (e: IOException) {
            throw ApiException("连接片头片尾服务失败，请稍后重试")
        }
    }

    private fun runSource(block: () -> Segments): SourceOutcome = try {
        SourceOutcome(block(), null)
    } catch (e: Exception) {
        SourceOutcome(null, e)
    }

    /** 文件名 → 检索条件；`{tmdb-123}` 直取，否则按清洗后的片名检索。 */
    internal fun parseQuery(fileName: String): Query? {
        var name = fileName.substringBeforeLast('.', fileName)
        val tmdbId = Regex("\\{tmdb(?:id)?[-=]?(\\d+)\\}", RegexOption.IGNORE_CASE)
            .find(name)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
        val episodeData = parseEpisode(name)
        name = name.replace(Regex("\\{tmdb(?:id)?[-=]?\\d+\\}", RegexOption.IGNORE_CASE), " ")
        name = name.replace(Regex("(?i)s(\\d{1,2})[ ._-]*e(\\d{1,3})"), " ")
        name = name.replace(Regex("(?i)(\\d{1,2})x(\\d{1,3})"), " ")
        name = name.replace(Regex("第\\s*\\d{1,3}\\s*[集话]"), " ")
        name = name.replace(Regex("(?i)(?:^|[ ._-])e(?:p)?(\\d{1,3})(?:[ ._-]|$)"), " ")
        val yearMatch = Regex("(?<!\\d)((?:19|20)\\d{2})(?!\\d)").find(name)
        val year = yearMatch?.groupValues?.getOrNull(1).orEmpty()
        var title = if (yearMatch != null) name.substring(0, yearMatch.range.first) else name
        title = title.replace(Regex("[\\[【(（].*?[\\]】)）]"), " ")
        title = title.replace('.', ' ').replace('_', ' ')
        listOf(
            "2160p", "1080p", "720p", "480p", "4k", "uhd", "hdr", "hdr10", "dv", "dolby", "vision",
            "bluray", "blu-ray", "web-dl", "webrip", "web", "hdtv", "remux", "bdrip", "dvdrip",
            "x264", "x265", "h264", "h265", "hevc", "avc", "aac", "ac3", "dts", "truehd", "atmos",
            "国语", "国配", "中字", "双语", "粤语", "英语", "简繁", "内嵌", "外挂",
        ).forEach { token ->
            title = title.replace(Regex("(?i)(^|[\\s\\-])" + Regex.escape(token) + "($|[\\s\\-])"), " ")
        }
        title = title.replace(Regex("(?i)(^|[\\s._-])(season\\s*\\d+|第\\s*\\d+\\s*季|s\\d{1,2})([\\s._-]|$)"), " ")
        title = title.replace(Regex("\\s+"), " ").trim().trim('-', '–', '—', ':', '：').trim()
        if (tmdbId <= 0 && title.isBlank()) return null
        val kind = if (episodeData != null || looksLikeTv(fileName)) "tv" else "movie"
        return Query(
            kind = kind,
            tmdbId = tmdbId,
            keyword = title,
            year = year,
            season = episodeData?.first ?: 1,
            episode = episodeData?.second ?: 0,
        )
    }

    private fun parseEpisode(name: String): Pair<Int, Int>? {
        Regex("(?i)s(\\d{1,2})[ ._-]*e(\\d{1,3})").find(name)?.let {
            return it.groupValues[1].toIntOrNull()?.let { season -> it.groupValues[2].toIntOrNull()?.let { ep -> season to ep } }
        }
        Regex("(?i)(\\d{1,2})x(\\d{1,3})").find(name)?.let {
            return it.groupValues[1].toIntOrNull()?.let { season -> it.groupValues[2].toIntOrNull()?.let { ep -> season to ep } }
        }
        Regex("第\\s*(\\d{1,3})\\s*[集话]").find(name)?.let {
            return 1 to (it.groupValues[1].toIntOrNull() ?: return null)
        }
        Regex("(?i)(?:^|[ ._-])e(?:p)?(\\d{1,3})(?:[ ._-]|$)").find(name)?.let {
            return 1 to (it.groupValues[1].toIntOrNull() ?: return null)
        }
        return null
    }

    private fun looksLikeTv(name: String): Boolean =
        Regex("(?i)(season\\s*\\d|第\\s*\\d+\\s*季|s\\d{1,2}(?:[ ._-]|$))").containsMatchIn(name)

    internal fun parseIntroDb(body: String): Pair<Int, Int> {
        val root = json.parseToJsonElement(body).jsonObject
        return spanEnd(root["intro"] as? JsonObject) to spanStart(root["outro"] as? JsonObject)
    }

    internal fun parseTheIntroDb(body: String): Pair<Int, Int> {
        val root = json.parseToJsonElement(body).jsonObject
        return (firstEndMillis(root["intro"]) / 1000).toInt() to (firstStartMillis(root["credits"]) / 1000).toInt()
    }

    private fun spanEnd(obj: JsonObject?): Int {
        val start = obj?.get("start_sec")?.jsonPrimitive?.doubleOrNull ?: return 0
        val end = obj["end_sec"]?.jsonPrimitive?.doubleOrNull ?: return 0
        return if (start >= 0 && end > start) floor(end).toInt() else 0
    }

    private fun spanStart(obj: JsonObject?): Int {
        val start = obj?.get("start_sec")?.jsonPrimitive?.doubleOrNull ?: return 0
        return if (start > 0) floor(start).toInt() else 0
    }

    private fun firstEndMillis(value: kotlinx.serialization.json.JsonElement?): Long {
        val array = value?.let { runCatching { it.jsonArray }.getOrNull() } ?: return 0
        for (element in array) {
            val obj = runCatching { element.jsonObject }.getOrNull() ?: continue
            val start = obj["start_ms"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            val end = obj["end_ms"]?.jsonPrimitive?.doubleOrNull ?: continue
            if (end > start) return end.toLong()
        }
        return 0
    }

    private fun firstStartMillis(value: kotlinx.serialization.json.JsonElement?): Long {
        val array = value?.let { runCatching { it.jsonArray }.getOrNull() } ?: return 0
        for (element in array) {
            val obj = runCatching { element.jsonObject }.getOrNull() ?: continue
            val start = obj["start_ms"]?.jsonPrimitive?.doubleOrNull ?: continue
            if (start > 0) return start.toLong()
        }
        return 0
    }

    companion object {
        val defaultClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .build()
        }
    }
}
