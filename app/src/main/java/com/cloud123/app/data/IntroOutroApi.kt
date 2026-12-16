package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.IntroSource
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
 * 在线片头片尾：文件名 → TMDB（取 IMDb 编号）→ IntroDB / TheIntroDB。
 *
 * 两家都是匿名只读服务，不注入 123 签名。片头存开始+结束秒数，
 * 片尾存「片尾开始秒数」，每次查询时按当前视频总时长换算成「距结尾秒数」。
 * 缓存只存原始段（不含换算结果）：时长未加载时查到的片尾不会被丢弃，
 * 时长就绪后再查直接用缓存换算；不同压制版本也不会串用旧换算值。
 * 网络失败不缓存；社区未收录缓存空结果，避免反复请求。
 */
class IntroOutroApi(private val http: OkHttpClient = defaultClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private val cache = ConcurrentHashMap<String, Cached>()

    data class Query(
        val kind: String, // movie / tv
        val tmdbId: Int,
        val keyword: String,
        val year: String,
        val season: Int,
        val episode: Int,
    )

    data class Result(
        /** 片头开始秒数；0 = 从开头。 */
        val introStartSeconds: Int,
        /** 片头结束秒数。 */
        val introSeconds: Int,
        /** 片尾距结尾秒数；时长未知时为 0（原始片尾开始位置已缓存，时长就绪后重查即可）。 */
        val outroSeconds: Int,
        val source: String,
        /**
         * 匹配是否可信：文件名带 {tmdb-编号}，或 TMDB 搜索结果片名精确命中
         * 且年份不冲突时为 true。不可信时调用方不得静默覆盖已有手动标记。
         */
        val confident: Boolean,
    )

    private data class Segments(
        val introStartSec: Int,
        val introEndSec: Int,
        val outroStartSec: Int,
        val source: String,
    )

    /** 缓存的原始段：片尾只存开始位置，换算在每次 lookup 时按当前时长做。 */
    private data class Cached(
        val introStartSec: Int,
        val introEndSec: Int,
        val outroStartSec: Int,
        val source: String,
        val confident: Boolean,
    ) {
        fun toResult(durationMs: Long): Result? {
            val durationSec = if (durationMs > 0) durationMs / 1000.0 else 0.0
            val outro = if (durationSec > 0 && outroStartSec > 0 && outroStartSec < durationSec) {
                floor(durationSec - outroStartSec).toInt()
            } else 0
            // outroStartSec > 0 但时长未知/不合时仍返回结果（outroSeconds=0），
            // 让调用方提示「已匹配到片尾」而不是误报未收录。
            return Result(introStartSec, introEndSec, outro, source, confident)
                .takeIf { introEndSec > 0 || outroStartSec > 0 }
        }
    }

    private data class SourceOutcome(val value: Segments?, val error: Exception?)

    suspend fun lookup(
        apiKey: String,
        fileName: String,
        durationMs: Long,
        source: IntroSource = IntroSource.AUTO,
    ): Result? {
        if (apiKey.isBlank()) throw ApiException("TMDB Key 为空，请在整理设置里填写（默认有内置 Key，主动清空后需自填）")
        val query = parseQuery(fileName)
            ?: throw ApiException("无法从文件名识别片名，暂不能在线匹配片头片尾")
        if (query.kind == "tv" && query.episode <= 0) {
            throw ApiException("文件名缺少集号，暂不能在线匹配片头片尾")
        }
        val (imdbId, confident) = resolveImdbId(apiKey, query)
        val key = "$imdbId|${query.kind}|${query.season}|${query.episode}|${source.key}|$confident"
        cache[key]?.let { return it.toResult(durationMs) }

        // 数据源设置真生效：选了哪家只查哪家，自动才两家并查合并。
        val outcomes = coroutineScope {
            val jobs = buildList {
                if (source != IntroSource.THEINTRODB) {
                    add(async(Dispatchers.IO) { runSource { fetchIntroDb(imdbId, query) } })
                }
                if (source != IntroSource.INTRODB) {
                    add(async(Dispatchers.IO) { runSource { fetchTheIntroDb(imdbId, query) } })
                }
            }
            jobs.map { it.await() }
        }
        val segments = outcomes.mapNotNull { it.value }
        if (segments.isEmpty()) {
            // 查的源全失败才报错；有一家正常返回（哪怕未收录）就按未收录处理。
            if (outcomes.all { it.error != null }) {
                throw outcomes.firstNotNullOf { it.error }
            }
            val empty = Cached(0, 0, 0, "", confident)
            cache[key] = empty
            return null
        }
        // 片头取结束最晚的一家，开始时间与结束取同一家，避免拼出不存在的段。
        val intro = segments.filter { it.introEndSec > 0 }.maxByOrNull { it.introEndSec }
        // 片尾优先 IntroDB（列表顺序即查询顺序）。
        val outroStart = segments.firstOrNull { it.outroStartSec > 0 }?.outroStartSec ?: 0
        val labels = segments
            .filter { it.introEndSec > 0 || it.outroStartSec > 0 }
            .map { it.source }
            .distinct().joinToString(" + ")
        val cached = Cached(
            introStartSec = intro?.introStartSec ?: 0,
            introEndSec = intro?.introEndSec ?: 0,
            outroStartSec = outroStart,
            source = labels.ifBlank { "在线数据" },
            confident = confident,
        )
        cache[key] = cached
        return cached.toResult(durationMs)
    }

    /** 返回 IMDb 编号与匹配是否可信（见 [Result.confident]）。 */
    private suspend fun resolveImdbId(apiKey: String, query: Query): Pair<String, Boolean> {
        var tmdbId = query.tmdbId
        // 文件名里带 {tmdb-编号} 是整理时写死的身份，不靠猜。
        var confident = tmdbId > 0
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
            // 片名（或原名）精确命中且年份不冲突才算可信；
            // 中文名/别名/无年份靠包含关系选中的可能选错条目。
            val exactName = listOf(best.title, best.originalTitle)
                .any { it.equals(query.keyword, ignoreCase = true) }
            confident = exactName && (query.year.isBlank() || best.year == query.year)
        }
        val imdb = AppGraph.tmdb.externalImdbId(apiKey, tmdbId, query.kind)
        if (imdb.isBlank()) throw ApiException("TMDB 条目没有 IMDb 编号，无法查询片头片尾")
        return imdb to confident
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
        if (code == 404) return Segments(0, 0, 0, "IntroDB")
        if (code != 200) throw ApiException("IntroDB 服务异常（HTTP $code）")
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
            throw ApiException("IntroDB 片头片尾数据解析失败")
        }
        val (introStart, introEnd) = span(root["intro"] as? JsonObject)
        val outro = spanStart(root["outro"] as? JsonObject)
        return Segments(introStart, introEnd, outro, "IntroDB")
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
        if (code == 404) return Segments(0, 0, 0, "TheIntroDB")
        if (code != 200) throw ApiException("TheIntroDB 服务异常（HTTP $code）")
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrElse {
            throw ApiException("TheIntroDB 片头片尾数据解析失败")
        }
        val (introStartMs, introEndMs) = firstSpanMillis(root["intro"])
        return Segments(
            (introStartMs / 1000).toInt(),
            (introEndMs / 1000).toInt(),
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

    /** (片头开始, 片头结束, 片尾开始) 秒。 */
    internal fun parseIntroDb(body: String): Triple<Int, Int, Int> {
        val root = json.parseToJsonElement(body).jsonObject
        val (start, end) = span(root["intro"] as? JsonObject)
        return Triple(start, end, spanStart(root["outro"] as? JsonObject))
    }

    /** (片头开始, 片头结束, 片尾开始) 秒。 */
    internal fun parseTheIntroDb(body: String): Triple<Int, Int, Int> {
        val root = json.parseToJsonElement(body).jsonObject
        val (startMs, endMs) = firstSpanMillis(root["intro"])
        return Triple(
            (startMs / 1000).toInt(),
            (endMs / 1000).toInt(),
            (firstStartMillis(root["credits"]) / 1000).toInt(),
        )
    }

    /** 片头段 (开始, 结束) 秒；开始缺失按 0（从开头），结束无效整段作废。 */
    private fun span(obj: JsonObject?): Pair<Int, Int> {
        if (obj == null) return 0 to 0
        val start = (obj["start_sec"]?.jsonPrimitive?.doubleOrNull ?: 0.0).coerceAtLeast(0.0)
        val end = obj["end_sec"]?.jsonPrimitive?.doubleOrNull ?: return 0 to 0
        return if (end > start) floor(start).toInt() to floor(end).toInt() else 0 to 0
    }

    private fun spanStart(obj: JsonObject?): Int {
        val start = obj?.get("start_sec")?.jsonPrimitive?.doubleOrNull ?: return 0
        return if (start > 0) floor(start).toInt() else 0
    }

    /** 第一段有效的 (开始, 结束) 毫秒；开始缺失按 0。 */
    private fun firstSpanMillis(value: kotlinx.serialization.json.JsonElement?): Pair<Long, Long> {
        val array = value?.let { runCatching { it.jsonArray }.getOrNull() } ?: return 0L to 0L
        for (element in array) {
            val obj = runCatching { element.jsonObject }.getOrNull() ?: continue
            val start = (obj["start_ms"]?.jsonPrimitive?.doubleOrNull ?: 0.0).coerceAtLeast(0.0)
            val end = obj["end_ms"]?.jsonPrimitive?.doubleOrNull ?: continue
            if (end > start) return start.toLong() to end.toLong()
        }
        return 0L to 0L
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
