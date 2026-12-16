package com.cloud123.app.data.remote

import com.cloud123.app.core.SeasonCapacity
import com.cloud123.app.core.SeasonStructure
import com.cloud123.app.data.TmdbApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.data.BoundedInput
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * 季策略分季结构数据源（对齐鸿蒙 `openapi/StrategySourceApi.ets`）：
 * CureTMDb 社区分季表 → Bangumi 续集链 → TMDB 官方季。
 *
 * 所有失败都降级到下一层，不阻塞整理；网络结果进程内缓存 24 小时。
 */
class StrategySourceApi {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    /** 策略源是可选增强：单次请求必须快速失败，不能把整理页卡在几十秒的网络等待上。 */
    private val http = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(8, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private data class CacheEntry(val at: Long, val structure: SeasonStructure?)

    private val cache = mutableMapOf<String, CacheEntry>()
    private var cureCache: Map<String, CureEntry>? = null
    private var cureCacheAt = 0L
    private var activeBangumiHost = ""

    private data class CureEntry(val name: String, val seasons: List<SeasonCapacity>)

    private data class BangumiSubject(
        val id: Int,
        val type: Int,
        val platform: String,
        val name: String,
        val nameCn: String,
        val date: String,
        val eps: Int,
        val totalEpisodes: Int,
        val relation: String,
    )

    suspend fun resolve(
        tmdbId: Int,
        title: String,
        englishTitle: String,
        year: String,
        tmdbSeasons: List<TmdbApi.Season>,
        genreIds: String = "",
    ): SeasonStructure = withContext(Dispatchers.IO) {
        val key = "tmdb:$tmdbId"
        cache[key]?.let { if (System.currentTimeMillis() - it.at <= 24 * 60 * 60 * 1000L) return@withContext it.structure ?: tmdbStructure(tmdbSeasons) }

        // 普通剧集 TMDB 官方只有一季时不存在可拆/可并的多季结构，直接返回，避免为“无需拆分”等几十秒网络。
        // 动画例外：TMDB 常把分割 cour 记成一季，仍需 CureTMDb / Bangumi 补真实分季。
        val official = tmdbStructure(tmdbSeasons)
        val animation = genreIds.split(',', '|', ' ').any { it.trim() == "16" }
        if (official.seasons.count { it.season > 0 && it.count > 0 } <= 1 && !animation) {
            cache[key] = CacheEntry(System.currentTimeMillis(), official)
            return@withContext official
        }

        val cured = strategyAttempt { loadCureStructure(tmdbId) }.getOrNull()
        if (cured != null && cured.seasons.size > 1) {
            cache[key] = CacheEntry(System.currentTimeMillis(), cured)
            return@withContext cured
        }

        val bangumi = strategyAttempt { loadBangumiStructure(title, englishTitle, year) }.getOrNull()
        if (bangumi != null && bangumi.seasons.size > 1) {
            cache[key] = CacheEntry(System.currentTimeMillis(), bangumi)
            return@withContext bangumi
        }

        val tmdb = official
        cache[key] = CacheEntry(System.currentTimeMillis(), tmdb)
        tmdb
    }

    private fun tmdbStructure(seasons: List<TmdbApi.Season>): SeasonStructure = SeasonStructure(
        source = "tmdb",
        sourceLabel = "TMDB 官方分季",
        seasons = seasons
            .filter { it.number >= 0 && it.episodeCount > 0 }
            .sortedBy { it.number }
            .map { SeasonCapacity(it.number, it.episodeCount, it.name, it.airDate) },
        detail = "TMDB 官方季集数据",
    )

    // ——— CureTMDb 社区分季表 ———

    private suspend fun loadCureStructure(tmdbId: Int): SeasonStructure? {
        val now = System.currentTimeMillis()
        val table = if (cureCache != null && now - cureCacheAt <= 24 * 60 * 60 * 1000L) {
            cureCache!!
        } else {
            fetchCureTable().also {
                cureCache = it
                cureCacheAt = now
            }
        }
        val entry = table[tmdbId.toString()] ?: return null
        val seasons = entry.seasons.filter { it.season > 0 && it.count > 0 }
        if (seasons.isEmpty()) return null
        return SeasonStructure(
            source = "curetmdb",
            sourceLabel = "CureTMDb 社区分季",
            seasons = seasons,
        )
    }

    private suspend fun fetchCureTable(): Map<String, CureEntry> {
        val urls = listOf(
            "https://cdn.jsdelivr.net/gh/wikrin/CureTMDb@main/tv.json",
            "https://raw.githubusercontent.com/wikrin/CureTMDb/main/tv.json",
        )
        var last: Throwable? = null
        for (url in urls) {
            try {
                val text = get(url, jsonHeaders)
                com.cloud123.app.data.BackupValidation.depth(text, 64)
                val root = json.parseToJsonElement(text).jsonObject
                val output = mutableMapOf<String, CureEntry>()
                root.forEach { (key, value) ->
                    val id = key.toIntOrNull() ?: return@forEach
                    val obj = value as? JsonObject ?: return@forEach
                    val raw = (obj["seasons"] as? JsonArray) ?: return@forEach
                    val seen = mutableSetOf<Int>()
                    val seasons = raw.mapNotNull { element ->
                        val seasonObj = element as? JsonObject ?: return@mapNotNull null
                        val number = seasonObj["season_number"]?.jsonPrimitive?.intOrNull
                            ?: seasonObj["season"]?.jsonPrimitive?.intOrNull
                            ?: return@mapNotNull null
                        val count = seasonObj["episode_count"]?.jsonPrimitive?.intOrNull
                            ?: seasonObj["count"]?.jsonPrimitive?.intOrNull
                            ?: 0
                        if (number <= 0 || count <= 0 || !seen.add(number)) return@mapNotNull null
                        SeasonCapacity(number, count, seasonObj["name"]?.jsonPrimitive?.contentOrNull.orEmpty())
                    }
                    if (seasons.isNotEmpty()) {
                        output[id.toString()] = CureEntry(
                            obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            seasons,
                        )
                    }
                }
                if (output.isNotEmpty()) return output
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel
            } catch (error: Exception) {
                last = error
            }
        }
        throw last ?: IllegalStateException("CureTMDb 分季表不可用")
    }

    // ——— Bangumi 续集链 ———

    private suspend fun loadBangumiStructure(title: String, englishTitle: String, year: String): SeasonStructure? {
        val keywords = listOf(title, englishTitle)
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()
            .take(3)
        for (keyword in keywords) {
            val subjects = strategyAttempt { bangumiSearch(keyword) }.getOrNull().orEmpty()
            val anchor = matchBangumi(subjects, title, englishTitle, year) ?: continue
            val chain = buildChain(anchor)
            if (chain.size > 1) {
                val seasons = chain.mapIndexed { index, subject ->
                    val count = if (subject.eps > 0) subject.eps else subject.totalEpisodes
                    SeasonCapacity(index + 1, count, subject.nameCn.ifBlank { subject.name }, subject.date)
                }
                return SeasonStructure(
                    source = "bangumi",
                    sourceLabel = "Bangumi 期结构",
                    seasons = seasons,
                    incomplete = seasons.any { it.count <= 0 },
                )
            }
        }
        return null
    }

    private fun matchBangumi(
        candidates: List<BangumiSubject>,
        title: String,
        englishTitle: String,
        year: String,
    ): BangumiSubject? {
        val mediaKeys = listOf(title, englishTitle)
            .map(::normalizeTitle)
            .filter { it.length >= 2 }
            .distinct()
        if (mediaKeys.isEmpty()) return null
        val mediaYear = year.take(4).toIntOrNull() ?: 0
        return candidates
            .filter { it.type == 2 && it.platform.uppercase() in setOf("TV", "WEB") }
            .mapNotNull { subject ->
                val keys = listOf(subject.nameCn, subject.name).map(::normalizeTitle).filter { it.isNotEmpty() }
                var quality = 0
                mediaKeys.forEach { media ->
                    keys.forEach { key ->
                        if (key == media) quality = maxOf(quality, 2)
                        else if (quality < 2 && (key.contains(media) || media.contains(key))) quality = maxOf(quality, 1)
                    }
                }
                if (quality == 0) return@mapNotNull null
                val subjectYear = subject.date.take(4).toIntOrNull() ?: 0
                if (mediaYear > 0 && subjectYear > 0 && kotlin.math.abs(subjectYear - mediaYear) > 1) {
                    return@mapNotNull null
                }
                Triple(subject, quality, subjectYear.takeIf { it > 0 } ?: 9999)
            }
            .sortedWith(compareByDescending<Triple<BangumiSubject, Int, Int>> { it.second }
                .thenBy { kotlin.math.abs(it.third - mediaYear) }
                .thenBy { it.first.nameCn.length })
            .firstOrNull()
            ?.first
    }

    private suspend fun buildChain(anchor: BangumiSubject): List<BangumiSubject> {
        if (anchor.platform.uppercase() !in setOf("TV", "WEB")) return emptyList()
        val chain = mutableListOf<BangumiSubject>()
        val visited = mutableSetOf<Int>()
        var current: BangumiSubject? = anchor
        while (current != null && chain.size < 40) {
            if (!visited.add(current.id)) break
            chain += current
            val relations = strategyAttempt { bangumiRelations(current.id) }.getOrDefault(emptyList())
            val anchorKeys = listOf(current.nameCn, current.name).map(::normalizeTitle).filter { it.isNotEmpty() }
            val stem = anchorKeys.firstOrNull().orEmpty()
            var next: BangumiSubject? = null
            for (relation in relations) {
                if (relation.relation != "续集" || relation.type != 2) continue
                if (relation.id <= 0 || visited.contains(relation.id)) continue
                val key = normalizeTitle(relation.nameCn.ifBlank { relation.name })
                if (key.isEmpty() || !sequelNameCompatible(key, stem)) continue
                if (current.date.isNotEmpty() && relation.date.isNotEmpty() && relation.date < current.date) continue
                val detail = strategyAttempt { bangumiSubject(relation.id) }.getOrNull() ?: continue
                if (detail.type != 2 || detail.platform.uppercase() !in setOf("TV", "WEB")) continue
                if (current.date.isNotEmpty() && detail.date.isNotEmpty() && detail.date < current.date) continue
                next = detail
                break
            }
            current = next
        }
        return chain
    }

    private suspend fun bangumiSearch(keyword: String): List<BangumiSubject> {
        val body = """{"keyword":${JsonPrimitive(keyword)}}"""
        val text = bangumiRequest("POST", "/v0/search/subjects", body)
        val root = json.parseToJsonElement(text).jsonObject
        val list = root["data"]?.jsonObject?.get("list")?.jsonArray ?: return emptyList()
        return list.mapNotNull { subjectOf(it as? JsonObject ?: return@mapNotNull null) }
    }

    private suspend fun bangumiSubject(id: Int): BangumiSubject? {
        val text = bangumiRequest("GET", "/v0/subjects/$id", null)
        return subjectOf(json.parseToJsonElement(text).jsonObject)
    }

    private suspend fun bangumiRelations(id: Int): List<BangumiSubject> {
        val text = bangumiRequest("GET", "/v0/subjects/$id/subjects", null)
        val array = json.parseToJsonElement(text) as? JsonArray ?: return emptyList()
        return array.mapNotNull { subjectOf(it as? JsonObject ?: return@mapNotNull null) }
    }

    private fun subjectOf(obj: JsonObject): BangumiSubject? {
        val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return null
        return BangumiSubject(
            id = id,
            type = obj["type"]?.jsonPrimitive?.intOrNull ?: 0,
            platform = obj["platform"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            name = obj["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            nameCn = obj["name_cn"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            date = obj["date"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            eps = obj["eps"]?.jsonPrimitive?.intOrNull ?: 0,
            totalEpisodes = obj["total_episodes"]?.jsonPrimitive?.intOrNull ?: 0,
            relation = obj["relation"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        )
    }

    private suspend fun bangumiRequest(method: String, path: String, body: String?): String {
        val hosts = if (activeBangumiHost.isNotEmpty()) {
            listOf(activeBangumiHost) + listOf("https://bgmapi.anibt.net", "https://api.bgm.tv").filter { it != activeBangumiHost }
        } else {
            listOf("https://bgmapi.anibt.net", "https://api.bgm.tv")
        }
        var last: Throwable? = null
        for (host in hosts) {
            try {
                val text = if (method == "POST") {
                    post("$host$path", body.orEmpty(), jsonHeaders)
                } else {
                    get("$host$path", jsonHeaders)
                }
                activeBangumiHost = host
                return text
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel
            } catch (error: Exception) {
                last = error
            }
        }
        throw last ?: IllegalStateException("Bangumi 接口不可用")
    }

    // ——— HTTP ———

    private val jsonHeaders = mapOf(
        "Accept" to "application/json",
        "Content-Type" to "application/json",
    )

    private suspend fun get(url: String, headers: Map<String, String>): String {
        val builder = Request.Builder().url(url).get()
        headers.forEach { (key, value) -> builder.header(key, value) }
        return CancellableHttp.use(http.newCall(builder.build())) { response, job ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            response.body?.byteStream()?.use { input -> BoundedInput.read(input, 16L * 1024 * 1024) { job.ensureActive() }.toString(Charsets.UTF_8) }.orEmpty()
        }
    }

    private suspend fun post(url: String, body: String, headers: Map<String, String>): String {
        val builder = Request.Builder().url(url).post(body.toRequestBody(jsonMedia))
        headers.forEach { (key, value) -> builder.header(key, value) }
        return CancellableHttp.use(http.newCall(builder.build())) { response, job ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            response.body?.byteStream()?.use { input -> BoundedInput.read(input, 16L * 1024 * 1024) { job.ensureActive() }.toString(Charsets.UTF_8) }.orEmpty()
        }
    }

    private fun normalizeTitle(value: String): String =
        value.lowercase().replace(Regex("[^a-z0-9\\u3400-\\u9fff]+"), "")

    private fun sequelNameCompatible(candidate: String, anchor: String): Boolean {
        if (candidate == anchor) return false
        if (candidate.contains(anchor) || anchor.contains(candidate)) return true
        val numbering = Regex("(?:第[0-9一二三四五六七八九十百千]+[季期部篇]|[0-9]{1,3}|[一二三四五六七八九十]{1,3}[季期部篇])")
            .find(anchor) ?: return false
        if (numbering.range.first < 2) return false
        val stem = anchor.substring(0, numbering.range.first)
        if (!candidate.startsWith(stem)) return false
        return Regex("^(?:第[0-9一二三四五六七八九十百千]+|[0-9]{1,3}|[一二三四五六七八九十]{1,3}[季期部篇])")
            .containsMatchIn(candidate.substring(stem.length))
    }
}

private inline fun <T> strategyAttempt(action: () -> T): Result<T> = try { Result.success(action()) }
catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
catch (error: Exception) { Result.failure(error) }
