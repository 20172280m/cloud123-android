package com.cloud123.app.data

import android.content.Context
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.Http
import com.cloud123.app.core.LumenCredentialStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

enum class LumenCategory(val key: String, val label: String) {
    ALL("all", "全部"),
    MOVIE("movie", "电影"),
    TV("tv", "电视剧"),
    ANIME("anime", "动漫"),
    KIDS("kids", "少儿"),
    DOC("doc", "纪录片"),
    VARIETY("variety", "综艺"),
    CONCERT("concert", "演唱会"),
}

enum class LumenSort(val label: String) {
    NEWEST("最新入库"),
    RATING("评分优先"),
    YEAR("年份优先"),
}

data class LumenRatings(
    val douban: Double = 0.0,
    val imdb: Double = 0.0,
    val tmdb: Double = 0.0,
) {
    val primaryScore: Double
        get() = when {
            douban > 0.0 -> douban
            imdb > 0.0 -> imdb
            tmdb > 0.0 -> tmdb
            else -> 0.0
        }

    val primaryLabel: String
        get() = when {
            douban > 0.0 -> "豆瓣 %.1f".format(douban)
            imdb > 0.0 -> "IMDb %.1f".format(imdb)
            tmdb > 0.0 -> "TMDB %.1f".format(tmdb)
            else -> ""
        }
}

data class LumenShareInfo(
    val fileCount: Int = 0,
    val totalBytes: Long = 0L,
    val totalSize: String = "",
    val quality: String = "",
)

data class LumenItem(
    val id: String,
    val titleZh: String,
    val titleEn: String = "",
    val titleOriginal: String = "",
    val pinyin: String = "",
    val year: Int = 0,
    val mediaType: String = "",
    val cat: String = "",
    val tmdbId: String = "",
    val imdbId: String = "",
    val genres: List<String> = emptyList(),
    val originCountry: String = "",
    val episodes: Int = 0,
    val seasons: Int = 0,
    val addedAt: String = "",
    val addedAtTs: Long = 0L,
    val posterRaw: String = "",
    val backdropRaw: String = "",
    val overview: String = "",
    val cast: String = "",
    val directors: String = "",
    val ratings: LumenRatings = LumenRatings(),
    val share: LumenShareInfo = LumenShareInfo(),
) {
    val displayTitle: String get() = titleZh.ifBlank { titleEn }.ifBlank { titleOriginal }.ifBlank { id }
    val cardPosterUrl: String get() = LumenUrls.cardPoster(posterRaw)
    val cardPosterFallback: String get() = LumenUrls.fallback(posterRaw)
    val detailPosterUrl: String get() = LumenUrls.detailPoster(posterRaw)
    val backdropUrl: String get() = LumenUrls.backdrop(backdropRaw)
    val backdropFallback: String get() = LumenUrls.fallback(backdropRaw)
    val catLabel: String get() = LumenCategory.entries.firstOrNull { it.key == cat }?.label ?: ""
}

data class LumenSubtitleTrack(
    val label: String,
    val flag: String = "",
    val format: String = "",
)

enum class LumenHighlightKind {
    DOLBY_VISION,
    HDR,
    AUDIO,
    FPS,
}

data class LumenHighlightBadge(
    val text: String,
    val kind: LumenHighlightKind,
)

data class LumenMediaInfo(
    val fileName: String = "",
    val fullText: String = "",
    val note: String = "",
    val rows: List<Pair<String, String>> = emptyList(),
) {
    /** 从代表文件名（或 MediaInfo Complete name）识别制作组名（如 CHD、UBWEB、7³ACG@OurBits）。 */
    val releaseGroup: String
        get() = LumenApi.extractReleaseGroup(fileName).ifBlank {
            LumenApi.extractReleaseGroup(LumenApi.extractMediaInfoFileName(fullText))
        }

    /** 从代表文件大小行提取紧凑时长（如 `1h 48m`）。 */
    val durationLabel: String
        get() = LumenApi.extractDurationLabel(rows)

    /** 从总码率行提取码率文案（如 `25.26 Mbps`）。 */
    val bitrateLabel: String
        get() = rows.firstOrNull { it.first == "总码率" }?.second?.trim().orEmpty()

    /** 从视频/音频参数提取核心规格亮点徽章（支持杜比视界与 HDR/HDR10 同时识别）。 */
    fun highlightBadges(quality: String = ""): List<LumenHighlightBadge> =
        LumenApi.extractMediaHighlightBadges(this, quality)

    fun highlightTags(quality: String = ""): List<String> =
        highlightBadges(quality).map { it.text }
}

data class LumenDetail(
    val overview: String = "",
    val cast: String = "",
    val directors: String = "",
    val ratings: LumenRatings = LumenRatings(),
    val share: LumenShareInfo = LumenShareInfo(),
    val mediaInfo: LumenMediaInfo? = null,
    val originCountryLabel: String = "",
    val originalLanguageLabel: String = "",
    val firstAirDate: String = "",
    val lastAirDate: String = "",
    val episodeRunTimeMin: Int = 0,
    val status: String = "",
    val networks: List<String> = emptyList(),
    val stills: List<String> = emptyList(),
)

data class LumenTransferResult(
    val url: String,
    val reused: Boolean = false,
)

class LumenAuthRequiredException(message: String = "请先输入光影阁访问口令") : Exception(message)

/** 光影阁海报/背景图地址解析（优先走站方 img.wg4k.com CDN，失败回退 TMDB）。 */
object LumenUrls {
    private const val IMG_HOST = "https://img.wg4k.com"
    private const val TMDB_HOST = "https://image.tmdb.org/t/p"
    private val prefixRegex = Regex("^([pba]):(.+)$")
    private val extRegex = Regex("\\.(jpe?g|png)$", RegexOption.IGNORE_CASE)

    fun cardPoster(raw: String, useCdn: Boolean = true): String {
        val m = prefixRegex.matchEntire(raw.trim()) ?: return raw.trim()
        val (kind, file) = m.destructured
        if (!useCdn) return "$TMDB_HOST/w500/$file"
        return if (kind == "p") {
            val base = file.replace(extRegex, "")
            "$IMG_HOST/img/w342/$base.webp"
        } else {
            val size = if (kind == "b") "w1280" else "w185"
            "$IMG_HOST/img/$size/$file"
        }
    }

    fun detailPoster(raw: String, useCdn: Boolean = true): String {
        val m = prefixRegex.matchEntire(raw.trim()) ?: return raw.trim()
        val (kind, file) = m.destructured
        val size = when (kind) {
            "b" -> "w1280"
            "a" -> "w185"
            else -> "w500"
        }
        return if (useCdn) "$IMG_HOST/img/$size/$file" else "$TMDB_HOST/$size/$file"
    }

    fun backdrop(raw: String, useCdn: Boolean = true): String = detailPoster(raw, useCdn)

    fun fallback(raw: String): String {
        val m = prefixRegex.matchEntire(raw.trim()) ?: return raw.trim()
        val (kind, file) = m.destructured
        val size = when (kind) {
            "b" -> "w1280"
            "a" -> "w185"
            else -> "w500"
        }
        return "$TMDB_HOST/$size/$file"
    }
}

/**
 * 光影阁 · LUMEN（默认 `https://lumen.wg4k.com`）轻量客户端：
 * - 认证：`POST /api/login` (`passcode`) → 提取 `__Host-pw_auth` Cookie 加密存储；
 * - 全部业务接口携带 `x-lumen: 1` 头；遇 401/403 自动用已保存口令静默重登一次；
 * - 片库 `data.json` 按 `/api/version` 做本机缓存，二次打开秒开。
 */
object LumenApi {
    private const val UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36"
    private const val CACHE_DATA_FILE = "lumen_data_v1.json"
    private const val CACHE_VER_FILE = "lumen_ver_v1.txt"
    private const val MAX_JSON_BYTES = 16L * 1024 * 1024

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val noRedirectClient by lazy {
        Http.client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .build()
    }
    private val apiClient by lazy {
        Http.client.newBuilder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var memoryItems: List<LumenItem>? = null

    fun clearMemoryCache(context: Context? = null) {
        memoryItems = null
        if (context != null) {
            runCatching { File(context.cacheDir, CACHE_DATA_FILE).delete() }
            runCatching { File(context.cacheDir, CACHE_VER_FILE).delete() }
        }
    }

    suspend fun login(passcode: String, baseUrl: String = LumenCredentialStore.loadBaseUrl()): String =
        withContext(Dispatchers.IO) {
            val cleanCode = passcode.trim()
            if (cleanCode.isEmpty()) throw LumenAuthRequiredException("请输入访问口令")
            val base = LumenCredentialStore.normalizeBaseUrl(baseUrl)
            val body = FormBody.Builder().add("passcode", cleanCode).build()
            val req = Request.Builder()
                .url("$base/api/login")
                .header("User-Agent", UA)
                .header("Origin", base)
                .header("Referer", "$base/")
                .post(body)
                .build()
            val (code, cookie, text) = CancellableHttp.use(noRedirectClient.newCall(req)) { res, _ ->
                val ck = parseSetCookies(res.headers.values("Set-Cookie"))
                val bodyText = if (res.code == 200) {
                    res.body?.byteStream()?.use { BoundedInput.read(it, 128L * 1024) }
                        ?.toString(Charsets.UTF_8).orEmpty()
                } else {
                    ""
                }
                Triple(res.code, ck, bodyText)
            }
            if (cookie.isBlank()) {
                val wrongPass = text.contains("口令") || code == 401 || code == 403
                throw LumenAuthRequiredException(if (wrongPass) "访问口令错误，请重试" else "登录失败（HTTP $code）")
            }
            LumenCredentialStore.saveBaseUrl(base)
            LumenCredentialStore.saveSession(passcode = cleanCode, cookie = cookie)
            cookie
        }

    suspend fun logout() = withContext(Dispatchers.IO) {
        val base = LumenCredentialStore.loadBaseUrl()
        val cookie = LumenCredentialStore.loadCookie()
        if (!cookie.isNullOrBlank()) {
            runCatching {
                val req = Request.Builder()
                    .url("$base/api/logout")
                    .header("User-Agent", UA)
                    .header("Referer", "$base/")
                    .header("Origin", base)
                    .header("x-lumen", "1")
                    .header("Cookie", cookie)
                    .post(ByteArray(0).toRequestBody(null))
                    .build()
                CancellableHttp.use(apiClient.newCall(req)) { _, _ -> }
            }
        }
        LumenCredentialStore.clearAll()
        memoryItems = null
    }

    suspend fun loadCatalog(context: Context, forceRefresh: Boolean = false): List<LumenItem> =
        withContext(Dispatchers.IO) {
            if (!forceRefresh) {
                memoryItems?.let { if (it.isNotEmpty()) return@withContext it }
            }
            val dataFile = File(context.cacheDir, CACHE_DATA_FILE)
            val verFile = File(context.cacheDir, CACHE_VER_FILE)

            if (!LumenCredentialStore.hasCredentials()) {
                throw LumenAuthRequiredException()
            }

            val remoteVer = runCatching {
                val rawVer = authedGet("/api/version")
                parseVersion(rawVer)
            }.getOrElse { err ->
                if (err is LumenAuthRequiredException) throw err
                ""
            }

            if (!forceRefresh && remoteVer.isNotEmpty() && dataFile.exists() && verFile.exists()) {
                val cachedVer = runCatching { verFile.readText(Charsets.UTF_8).trim() }.getOrDefault("")
                if (cachedVer == remoteVer) {
                    val cached = runCatching { parseCatalogJson(dataFile.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
                    if (cached.isNotEmpty()) {
                        memoryItems = cached
                        return@withContext cached
                    }
                }
            }

            val rawJson = try {
                authedGet(if (forceRefresh) "/data.json?fresh=1" else "/data.json")
            } catch (err: Exception) {
                if (err is LumenAuthRequiredException) throw err
                // 离线或瞬时故障时回退本地缓存
                if (dataFile.exists()) {
                    val cached = runCatching { parseCatalogJson(dataFile.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
                    if (cached.isNotEmpty()) {
                        memoryItems = cached
                        return@withContext cached
                    }
                }
                throw err
            }

            val parsed = parseCatalogJson(rawJson)
            if (parsed.isEmpty()) {
                throw IllegalStateException("光影阁片库返回为空")
            }
            memoryItems = parsed
            runCatching {
                dataFile.writeText(rawJson, Charsets.UTF_8)
                if (remoteVer.isNotEmpty()) verFile.writeText(remoteVer, Charsets.UTF_8)
            }
            parsed
        }

    suspend fun fetchDetail(id: String): LumenDetail = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(id, "UTF-8")
        val raw = authedGet("/api/detail?id=$encoded")
        parseDetailJson(raw)
    }

    suspend fun requestTransfer(id: String): LumenTransferResult = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(id, "UTF-8")
        val raw = authedPost("/api/transfer?id=$encoded")
        parseTransferJson(raw)
    }

    private suspend fun authedGet(path: String): String = authedRequest(path, isPost = false)
    private suspend fun authedPost(path: String): String = authedRequest(path, isPost = true)

    private suspend fun authedRequest(path: String, isPost: Boolean): String {
        val base = LumenCredentialStore.loadBaseUrl()
        var cookie = LumenCredentialStore.loadCookie()
        if (cookie.isNullOrBlank()) {
            val savedCode = LumenCredentialStore.loadPasscode() ?: throw LumenAuthRequiredException()
            cookie = login(savedCode, base)
        }
        val first = exec(base, path, cookie, isPost)
        if (first.first == 401 || first.first == 403) {
            val savedCode = LumenCredentialStore.loadPasscode()
            if (!savedCode.isNullOrBlank()) {
                LumenCredentialStore.clearCookie()
                val refreshed = login(savedCode, base)
                val second = exec(base, path, refreshed, isPost)
                if (second.first in 200..299) return second.second
                if (second.first == 401 || second.first == 403) {
                    throw LumenAuthRequiredException("访问口令已失效，请重新输入")
                }
                throw IllegalStateException("光影阁请求失败（HTTP ${second.first}）")
            }
            throw LumenAuthRequiredException("登录状态已过期，请重新输入访问口令")
        }
        if (first.first !in 200..299) {
            throw IllegalStateException("光影阁请求失败（HTTP ${first.first}）")
        }
        return first.second
    }

    private suspend fun exec(base: String, path: String, cookie: String, isPost: Boolean): Pair<Int, String> {
        val builder = Request.Builder()
            .url("$base$path")
            .header("User-Agent", UA)
            .header("Referer", "$base/")
            .header("Origin", base)
            .header("x-lumen", "1")
            .header("Cookie", cookie)
        if (isPost) {
            builder.post(ByteArray(0).toRequestBody(null))
        } else {
            builder.get()
        }
        return CancellableHttp.use(apiClient.newCall(builder.build())) { res, _ ->
            val text = res.body?.byteStream()?.use { BoundedInput.read(it, MAX_JSON_BYTES) }
                ?.toString(Charsets.UTF_8).orEmpty()
            res.code to text
        }
    }

    internal fun parseSetCookies(setCookieHeaders: List<String>): String =
        setCookieHeaders.mapNotNull { line ->
            val pair = line.substringBefore(';').trim()
            if (pair.contains('=')) pair else null
        }.joinToString("; ")

    internal fun parseVersion(raw: String): String {
        val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return ""
        return obj.str("v")
    }

    internal fun parseCatalogJson(raw: String): List<LumenItem> {
        val arr = json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id")
            if (id.isBlank()) return@mapNotNull null
            val rawTmdb = obj.str("tmdbId")
                .ifBlank { obj.str("tmdb_id") }
                .ifBlank { parseTmdbIdFromLumenId(id) }
            val rawImdb = obj.str("imdbId").ifBlank { obj.str("imdb_id") }
            LumenItem(
                id = id,
                titleZh = obj.str("titleZh"),
                titleEn = obj.str("titleEn"),
                titleOriginal = obj.str("titleOriginal"),
                pinyin = obj.str("py"),
                year = obj.int("year"),
                mediaType = obj.str("mediaType"),
                cat = obj.str("cat"),
                tmdbId = rawTmdb.filter { it.isDigit() },
                imdbId = rawImdb.trim(),
                genres = obj.strList("genres"),
                originCountry = obj.str("originCountry"),
                episodes = obj.int("episodes"),
                seasons = obj.int("seasons"),
                addedAt = obj.str("addedAt"),
                addedAtTs = obj.long("addedAtTs"),
                posterRaw = obj.str("posterUrl"),
                backdropRaw = obj.str("backdropUrl"),
                overview = obj.str("overview"),
                cast = obj.str("cast"),
                directors = obj.str("directors"),
                ratings = parseRatings(obj["ratings"] as? JsonObject),
                share = parseShare(obj["share"] as? JsonObject),
            )
        }
    }

    internal fun parseDetailJson(raw: String): LumenDetail {
        val obj = json.parseToJsonElement(raw) as? JsonObject ?: return LumenDetail()
        val mi = obj["mediaInfo"] as? JsonObject
        val mediaInfo = mi?.let {
            val rows = (it["rows"] as? JsonArray).orEmpty().mapNotNull { r ->
                val pair = r as? JsonArray ?: return@mapNotNull null
                if (pair.size < 2) return@mapNotNull null
                val k = (pair[0] as? JsonPrimitive)?.contentOrNull.orEmpty()
                val v = (pair[1] as? JsonPrimitive)?.contentOrNull.orEmpty()
                if (k.isBlank() && v.isBlank()) null else k to v
            }
            LumenMediaInfo(
                fileName = it.str("fileName"),
                fullText = it.str("fullText"),
                note = it.str("note"),
                rows = rows,
            )
        }
        return LumenDetail(
            overview = obj.str("overview"),
            cast = obj.str("cast"),
            directors = obj.str("directors"),
            ratings = parseRatings(obj["ratings"] as? JsonObject),
            share = parseShare(obj["share"] as? JsonObject),
            mediaInfo = mediaInfo,
            originCountryLabel = obj.str("originCountryLabel"),
            originalLanguageLabel = obj.str("originalLanguageLabel"),
            firstAirDate = obj.str("firstAirDate"),
            lastAirDate = obj.str("lastAirDate"),
            episodeRunTimeMin = obj.int("episodeRunTimeMin"),
            status = obj.str("status"),
            networks = obj.strList("networks"),
            stills = obj.strList("stills"),
        )
    }

    private val mediaExtRegex = Regex(
        """\.(mkv|mp4|ts|m2ts|iso|avi|mov|wmv|flv|webm|rmvb|mpg|mpeg|m4v|strm)$""",
        RegexOption.IGNORE_CASE,
    )
    private val lumenTmdbIdRegex = Regex("""^tmdb-(?:movie|tv)-(\d+)$""", RegexOption.IGNORE_CASE)

    internal fun parseTmdbIdFromLumenId(id: String): String =
        lumenTmdbIdRegex.matchEntire(id.trim())?.groupValues?.getOrNull(1).orEmpty()
    private val trailingBracketRegex = Regex("""(?:\s*\.?\s*(?:\[[^\]]*\]|【[^】]*】|\([^)]*\)|\{[^}]*\}))+$""")
    private val episodeTokenRegex = Regex("""^(?:S\d+)?E[P]?\d+$|^Part\d+$|^CD\d+$|^Disc\d+$""", RegexOption.IGNORE_CASE)
    private val resolutionTokenRegex = Regex("""^\d{3,4}[pi]$""", RegexOption.IGNORE_CASE)
    private val completeNameRegex = Regex("""(?im)^\s*Complete name\s*:\s*(.+)$""")
    private val nonGroupTokens = setOf(
        "dl", "rip", "ray", "hd", "ma", "es", "x", "bit", "hdr", "hdr10", "dv", "dovi",
        "hevc", "avc", "h264", "h265", "x264", "x265", "remux", "bluray", "bdrip", "webrip",
        "webdl", "web", "aac", "ac3", "eac3", "ddp", "dd", "dts", "flac", "lpcm", "truehd",
        "atmos", "raw", "chs", "cht", "gb", "big5", "4k", "8k", "uhd", "sdr", "fps",
    )

    private val subtitleFormatTokenRegex = Regex(
        """^(?:PGS|SRT|ASS|SSA|VobSub|SUP|SUB|WEBVTT|VTT|TX3G)(?:\s*/\s*(?:PGS|SRT|ASS|SSA|VobSub|SUP|SUB|WEBVTT|VTT|TX3G))*$""",
        RegexOption.IGNORE_CASE,
    )
    private val trailingSubtitleFormatRegex = Regex(
        """(?:^|\s)((?:PGS|SRT|ASS|SSA|VobSub|SUP|SUB|WEBVTT|VTT|TX3G)(?:\s*/\s*(?:PGS|SRT|ASS|SSA|VobSub|SUP|SUB|WEBVTT|VTT|TX3G))*)$""",
        RegexOption.IGNORE_CASE,
    )
    private val subtitleFlagRegex = Regex("""[（(]\s*(默认强制|强制默认|默认|强制|Default|Forced)\s*[）)]""", RegexOption.IGNORE_CASE)
    private val subtitleTitleRegex = Regex("""「([^」]+)」""")
    private val chineseHintKeywords = listOf("简体", "繁体", "简英", "繁英", "双语", "中文", "中英", "国语", "粤语", "简中", "繁中")

    private fun normalizeSubtitleFormat(raw: String): String =
        raw.split('/').map { token ->
            val t = token.trim()
            if (t.equals("vobsub", ignoreCase = true)) "VobSub" else t.uppercase()
        }.joinToString("/")

    private fun normalizeSubtitleLang(raw: String): String {
        val t = raw.trim()
        return when (t.lowercase()) {
            "chinese (simplified)", "zh-hans", "zh-cn", "chs" -> "简中"
            "chinese (traditional)", "zh-hant", "zh-tw", "zh-hk", "cht" -> "繁中"
            "chinese", "zh", "zho", "chi", "cmn" -> "中文"
            "english", "en", "eng" -> "英语"
            "japanese", "ja", "jpn" -> "日语"
            "korean", "ko", "kor" -> "韩语"
            "cantonese", "yue" -> "粤语"
            "french", "fr", "fra", "fre" -> "法语"
            "german", "de", "deu", "ger" -> "德语"
            "spanish", "es", "spa" -> "西语"
            "russian", "ru", "rus" -> "俄语"
            "italian", "it", "ita" -> "意语"
            "portuguese", "pt", "por" -> "葡语"
            "thai", "th", "tha" -> "泰语"
            "vietnamese", "vi", "vie" -> "越语"
            "indonesian", "id", "ind" -> "印尼语"
            "arabic", "ar", "ara" -> "阿语"
            else -> t
        }
    }

    private fun normalizeSubtitleTitle(raw: String): String {
        val t = raw.trim()
        return when (t.lowercase().replace(Regex("""\s+"""), " ")) {
            "simplified chinese", "chinese simplified" -> "简中"
            "traditional chinese", "chinese traditional" -> "繁中"
            "simplified chinese(singapore)", "simplified chinese (singapore)" -> "简中 · 新加坡"
            "traditional chinese(hong kong)", "traditional chinese (hong kong)" -> "繁中 · 香港"
            "traditional chinese(taiwan)", "traditional chinese (taiwan)" -> "繁中 · 台湾"
            "english" -> "英语"
            "chinese" -> "中文"
            else -> t
        }
    }

    /** 将 MediaInfo 字幕长字符串拆分为逐条结构化字幕轨，避免多条字幕挤成一团且保留完整信息。 */
    internal fun parseSubtitleTracks(raw: String): List<LumenSubtitleTrack> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val pieces = trimmed.split(Regex("""\s+/\s+|\r?\n"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        // 把形如 `Chinese (Simplified) ASS / SRT` 中被拆散的纯格式后缀拼回上一条
        val merged = mutableListOf<String>()
        for (piece in pieces) {
            if (merged.isNotEmpty() && subtitleFormatTokenRegex.matches(piece)) {
                merged[merged.lastIndex] = "${merged.last()}/${piece.trim()}"
            } else {
                merged += piece
            }
        }
        return merged.map { entry ->
            var rest = entry
            var format = ""
            val fmtMatch = trailingSubtitleFormatRegex.find(rest)
            if (fmtMatch != null) {
                format = normalizeSubtitleFormat(fmtMatch.groupValues[1])
                rest = rest.substring(0, fmtMatch.range.first).trim()
            }
            var flag = ""
            val flagMatch = subtitleFlagRegex.find(rest)
            if (flagMatch != null) {
                flag = when (flagMatch.groupValues[1].lowercase()) {
                    "default" -> "默认"
                    "forced" -> "强制"
                    else -> flagMatch.groupValues[1]
                }
                rest = (rest.substring(0, flagMatch.range.first) + " " + rest.substring(flagMatch.range.last + 1)).trim()
            }
            var title = ""
            val titleMatch = subtitleTitleRegex.find(rest)
            if (titleMatch != null) {
                title = normalizeSubtitleTitle(titleMatch.groupValues[1])
                rest = (rest.substring(0, titleMatch.range.first) + " " + rest.substring(titleMatch.range.last + 1)).trim()
            }
            val lang = normalizeSubtitleLang(rest)
            val label = when {
                title.isEmpty() -> lang
                lang.isEmpty() -> title
                title.equals(lang, ignoreCase = true) -> lang
                title.startsWith(lang) -> title
                lang in setOf("简中", "繁中", "中文") && chineseHintKeywords.any { title.contains(it) } -> title
                else -> "$lang · $title"
            }.ifBlank { entry }
            LumenSubtitleTrack(label = label, flag = flag, format = format)
        }
    }

    /** 将多条音频轨（按 `;` / `；` 分隔）拆分为逐行展示。 */
    internal fun parseAudioTracks(raw: String): List<String> =
        raw.trim()
            .split(Regex("""\s*[;；]\s*|\r?\n"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private val durationPairRegex = Regex("""(?:时长\s*)?(\d+)\s*h\s*(\d+)\s*min""", RegexOption.IGNORE_CASE)
    private val durationHourOnlyRegex = Regex("""(?:时长\s*)?(\d+)\s*h\b""", RegexOption.IGNORE_CASE)
    private val durationMinOnlyRegex = Regex("""(?:时长\s*)?(\d+)\s*min\b""", RegexOption.IGNORE_CASE)

    /** 提取紧凑时长文案（如 `1 h 48 min` → `1h 48m`）。 */
    internal fun extractDurationLabel(rows: List<Pair<String, String>>): String {
        val raw = rows.firstOrNull { it.first.contains("大小") || it.first.contains("时长") }?.second.orEmpty()
        if (raw.isBlank()) return ""
        durationPairRegex.find(raw)?.let { m ->
            return "${m.groupValues[1]}h ${m.groupValues[2]}m"
        }
        durationHourOnlyRegex.find(raw)?.let { m ->
            return "${m.groupValues[1]}h"
        }
        durationMinOnlyRegex.find(raw)?.let { m ->
            return "${m.groupValues[1]}m"
        }
        return ""
    }

    private val dvTokenRegex = Regex("""(?:^|[.\s_\-])DV(?:[.\s_\-]|$)""")
    private val hdrWordRegex = Regex("""(?i)(?:^|[.\s_\-])HDR(?:[.\s_\-]|$)""")
    private val hlgWordRegex = Regex("""(?i)(?:^|[.\s_\-])HLG(?:[.\s_\-]|$)""")

    /** 从视频/音频参数中提取规格亮点徽章（支持双层片源同时识别杜比视界 + HDR/HDR10 及音轨/高帧率）。 */
    internal fun extractMediaHighlightBadges(mi: LumenMediaInfo, quality: String = ""): List<LumenHighlightBadge> {
        val videoText = mi.rows.firstOrNull { it.first == "视频" }?.second.orEmpty()
        val audioText = mi.rows.firstOrNull { it.first == "音频" }?.second.orEmpty()
        val combined = "$videoText ${mi.fileName}"
        val qLower = quality.lowercase()
        val badges = mutableListOf<LumenHighlightBadge>()

        val hasDolbyVision = combined.contains("Dolby Vision", ignoreCase = true) ||
            combined.contains("DoVi", ignoreCase = true) ||
            dvTokenRegex.containsMatchIn(mi.fileName)
        if (hasDolbyVision && !qLower.contains("杜比视界")) {
            badges += LumenHighlightBadge("杜比视界", LumenHighlightKind.DOLBY_VISION)
        }

        // 与杜比视界独立识别：双层片源（如 DV.HDR / DoVi HDR10）可同时展示 HDR 兼容信息
        val hdrTag = when {
            combined.contains("HDR10+", ignoreCase = true) -> "HDR10+"
            combined.contains("HDR10", ignoreCase = true) -> "HDR10"
            hdrWordRegex.containsMatchIn(combined) -> "HDR"
            hlgWordRegex.containsMatchIn(combined) -> "HLG"
            else -> ""
        }
        if (hdrTag.isNotBlank() && !qLower.contains(hdrTag.lowercase())) {
            badges += LumenHighlightBadge(hdrTag, LumenHighlightKind.HDR)
        }

        val audioCombined = "$audioText ${mi.fileName}"
        val audioTag = when {
            audioCombined.contains("Atmos", ignoreCase = true) -> "全景声"
            audioCombined.contains("DTS-HD MA", ignoreCase = true) ||
                audioCombined.contains("DTS.HD.MA", ignoreCase = true) -> "DTS-HD MA"
            audioCombined.contains("DTS:X", ignoreCase = true) ||
                audioCombined.contains("DTS-X", ignoreCase = true) -> "DTS:X"
            audioCombined.contains("TrueHD", ignoreCase = true) -> "TrueHD"
            audioCombined.contains("DTS-HD", ignoreCase = true) -> "DTS-HD"
            else -> ""
        }
        if (audioTag.isNotBlank() && !qLower.contains(audioTag.lowercase())) {
            badges += LumenHighlightBadge(audioTag, LumenHighlightKind.AUDIO)
        }

        if (badges.size < 3 && Regex("""(?i)(?:60|120)\s*fps""").containsMatchIn(combined)) {
            val fps = if (Regex("""(?i)120\s*fps""").containsMatchIn(combined)) "120fps" else "60fps"
            if (!qLower.contains(fps)) {
                badges += LumenHighlightBadge(fps, LumenHighlightKind.FPS)
            }
        }
        return badges
    }

    internal fun extractMediaInfoFileName(fullText: String): String {
        if (fullText.isBlank()) return ""
        return completeNameRegex.find(fullText)?.groupValues?.getOrNull(1)?.trim().orEmpty()
    }

    /**
     * 识别常见 PT/Scene 命名中末尾横杠后的制作组（如 `...-CHD.mkv`、`...-7³ACG@OurBits.mkv`、`...-M-Team.mkv`），
     * 同时过滤 `WEB-DL`、`Blu-Ray`、`DTS-HD`、`10-bit`、`S01E01-E02` 等非制作组技术后缀。
     */
    internal fun extractReleaseGroup(fileName: String): String {
        val base = fileName.trim().substringAfterLast('/').substringAfterLast('\\').trim()
        if (base.isEmpty()) return ""
        val withoutExt = mediaExtRegex.replace(base, "").trim()
        val stem = trailingBracketRegex.replace(withoutExt, "").trim()
        val dashIdx = stem.lastIndexOf('-')
        if (dashIdx <= 0 || dashIdx >= stem.lastIndex) return ""

        val afterDash = stem.substring(dashIdx + 1)
        if (afterDash.isEmpty() || afterDash.first().isWhitespace()) return ""

        // 兼容形如 `-M-Team`、`-D-Z0N3` 这类单字母前缀带横杠的制作组
        var candidate = afterDash
        var prefix = stem.substring(0, dashIdx)
        if (prefix.length >= 2 &&
            prefix[prefix.lastIndex].isLetter() &&
            prefix[prefix.lastIndex - 1] == '-'
        ) {
            candidate = "${prefix.last()}-$afterDash"
            prefix = prefix.substring(0, prefix.lastIndex - 1)
        }

        if (candidate.length !in 2..32) return ""
        if (candidate.any { it.isWhitespace() || it == '.' || it == ':' || it == '：' || it == '/' || it == '\\' || it == '{' || it == '}' }) {
            return ""
        }
        if (candidate.all { it.isDigit() }) return ""

        val lower = candidate.lowercase()
        if (lower in nonGroupTokens) return ""
        if (episodeTokenRegex.matches(candidate) || resolutionTokenRegex.matches(candidate)) return ""

        val prefixLower = prefix.lowercase()
        if ((prefixLower.endsWith("web") && (lower == "dl" || lower == "rip")) ||
            (prefixLower.endsWith("blu") && lower == "ray") ||
            (prefixLower.endsWith("dts") && (lower == "hd" || lower == "x" || lower == "es")) ||
            (prefixLower.endsWith("hdr") && (lower == "10" || lower == "10+"))
        ) {
            return ""
        }
        return candidate
    }

    internal fun parseTransferJson(raw: String): LumenTransferResult {
        val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: throw IllegalStateException("转存接口返回异常")
        val url = obj.str("url")
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            val msg = obj.str("error").ifBlank { obj.str("message") }.ifBlank { "未能获取 123 云盘转存链接" }
            throw IllegalStateException(msg)
        }
        val reused = (obj["reused"] as? JsonPrimitive)?.contentOrNull.equals("true", ignoreCase = true)
        return LumenTransferResult(url = url, reused = reused)
    }

    fun filterAndSort(
        items: List<LumenItem>,
        category: LumenCategory,
        query: String,
        sort: LumenSort,
    ): List<LumenItem> {
        val kw = query.trim().lowercase()
        val filtered = items.asSequence()
            .filter { category == LumenCategory.ALL || it.cat == category.key }
            .filter { item ->
                if (kw.isEmpty()) true
                else item.titleZh.lowercase().contains(kw) ||
                    item.titleEn.lowercase().contains(kw) ||
                    item.titleOriginal.lowercase().contains(kw) ||
                    item.pinyin.lowercase().contains(kw) ||
                    item.cast.lowercase().contains(kw) ||
                    item.directors.lowercase().contains(kw) ||
                    item.genres.any { it.lowercase().contains(kw) } ||
                    (item.year > 0 && item.year.toString() == kw)
            }
            .toList()
        return when (sort) {
            LumenSort.NEWEST -> filtered.sortedWith(
                compareByDescending<LumenItem> { it.addedAtTs }
                    .thenByDescending { it.addedAt },
            )
            LumenSort.RATING -> filtered.sortedWith(
                compareByDescending<LumenItem> { it.ratings.primaryScore }
                    .thenByDescending { it.addedAtTs },
            )
            LumenSort.YEAR -> filtered.sortedWith(
                compareByDescending<LumenItem> { it.year }
                    .thenByDescending { it.ratings.primaryScore },
            )
        }
    }

    private fun parseRatings(obj: JsonObject?): LumenRatings {
        if (obj == null) return LumenRatings()
        return LumenRatings(
            douban = ((obj["douban"] as? JsonObject)?.get("score") as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            imdb = ((obj["imdb"] as? JsonObject)?.get("score") as? JsonPrimitive)?.doubleOrNull ?: 0.0,
            tmdb = ((obj["tmdb"] as? JsonObject)?.get("score") as? JsonPrimitive)?.doubleOrNull ?: 0.0,
        )
    }

    private fun parseShare(obj: JsonObject?): LumenShareInfo {
        if (obj == null) return LumenShareInfo()
        return LumenShareInfo(
            fileCount = obj.int("fileCount"),
            totalBytes = obj.long("totalBytes"),
            totalSize = obj.str("totalSize"),
            quality = obj.str("quality"),
        )
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()

    private fun JsonObject.int(key: String): Int {
        val p = this[key] as? JsonPrimitive ?: return 0
        return p.intOrNull ?: p.contentOrNull?.toIntOrNull() ?: 0
    }

    private fun JsonObject.long(key: String): Long {
        val p = this[key] as? JsonPrimitive ?: return 0L
        return p.longOrNull ?: p.contentOrNull?.toLongOrNull() ?: 0L
    }

    private fun JsonObject.strList(key: String): List<String> =
        (this[key] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
            .filter { it.isNotEmpty() }
}
