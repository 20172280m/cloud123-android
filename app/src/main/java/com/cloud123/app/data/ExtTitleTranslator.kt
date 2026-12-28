package com.cloud123.app.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AiSubtitleConfig
import com.cloud123.app.core.AiSubtitlePrefs
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.ResourceSourcePrefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 扩展片库外文标题翻译服务（默认译为简体中文）：
 * - 优先复用「AI 字幕」已配置的 OpenAI 兼容接口（含本地 Ollama）；
 * - 未配置 AI 接口或 AI 请求失败时，自动回退免费公开翻译接口（Google GTX → MyMemory）；
 * - 保留番号前缀（如 ONEX-081），跳过纯中文标题，并持久化 LRU 缓存（最多 600 条）。
 */
object ExtTitleTranslator {
    private const val MAX_CACHE_SIZE = 600
    private const val AI_BATCH_SIZE = 12
    private const val FREE_CONCURRENCY = 3
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val JAPANESE_KANA_REGEX = Regex("""[\u3040-\u30FF\u31F0-\u31FF]""")
    private val KOREAN_HANGUL_REGEX = Regex("""[\uAC00-\uD7AF\u1100-\u11FF]""")
    private val CJK_IDEOGRAPH_REGEX = Regex("""[\u4E00-\u9FFF]""")
    private val LATIN_LETTER_REGEX = Regex("""[A-Za-z]""")
    private val TECH_TOKEN_REGEX = Regex(
        """\b(?:[A-Za-z]{2,6}-\d{2,6}|1080[pi]|2160[pi]|720[pi]|4k|8k|fhd|uhd|hd|sd|hdr10\+?|hdr|web-?dl|bluray|bdrip|remux|h\.?26[45]|hevc|x26[45]|aac|flac|mp4|mkv|avi|chs|cht|eng|sub|uncensored|censored)\b""",
        RegexOption.IGNORE_CASE,
    )

    private val cacheLock = Mutex()
    private val inflightLock = Any()
    private val cacheMap = LinkedHashMap<String, String>(64, 0.75f, true)
    private var loadedFromPrefs = false

    private val aiClient: OkHttpClient by lazy {
        AppGraph.http.newBuilder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(35, TimeUnit.SECONDS)
            .build()
    }

    private val freeFastClient: OkHttpClient by lazy {
        AppGraph.http.newBuilder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val freeFallbackClient: OkHttpClient by lazy {
        AppGraph.http.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    var cacheRevision by mutableIntStateOf(0)
        private set

    private fun ensureLoadedLocked() {
        if (loadedFromPrefs) return
        loadedFromPrefs = true
        val raw = runCatching { ResourceSourcePrefs.loadExtTitleCacheJson() }.getOrDefault("")
        if (raw.isBlank()) return
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = obj.optString(k).trim()
            if (k.isNotBlank() && v.isNotBlank()) cacheMap[k] = v
        }
    }

    private fun persistCacheLocked() {
        while (cacheMap.size > MAX_CACHE_SIZE) {
            val first = cacheMap.entries.iterator()
            if (!first.hasNext()) break
            first.next()
            first.remove()
        }
        val obj = JSONObject()
        cacheMap.forEach { (k, v) -> obj.put(k, v) }
        runCatching { ResourceSourcePrefs.saveExtTitleCacheJson(obj.toString()) }
    }

    fun getCached(rawTitle: String): String? {
        val key = rawTitle.trim()
        if (key.isEmpty()) return null
        synchronized(inflightLock) {
            ensureLoadedLocked()
            return cacheMap[key]
        }
    }

    fun displayTitle(rawTitle: String, showTranslated: Boolean): String {
        if (!showTranslated) return rawTitle
        return getCached(rawTitle) ?: rawTitle
    }

    /** 判断标题是否包含需要翻译为简体中文的日/韩/英文正文（自动忽略番号与画质标签）。 */
    fun needsTranslation(rawTitle: String, code: String = ""): Boolean {
        val stripped = stripForDetection(rawTitle, code)
        if (stripped.isBlank()) return false
        if (JAPANESE_KANA_REGEX.containsMatchIn(stripped)) return true
        if (KOREAN_HANGUL_REGEX.containsMatchIn(stripped)) return true
        val latinCount = LATIN_LETTER_REGEX.findAll(stripped).count()
        val cjkCount = CJK_IDEOGRAPH_REGEX.findAll(stripped).count()
        return latinCount >= 6 && latinCount > cjkCount * 2
    }

    private fun stripForDetection(rawTitle: String, code: String): String {
        var text = rawTitle.trim()
        if (code.isNotBlank()) {
            text = text.replace(code.trim(), "", ignoreCase = true)
        }
        text = TECH_TOKEN_REGEX.replace(text, " ")
        return text.trim()
    }

    /** 拆分标题开头的番号前缀，避免翻译器破坏番号大小写或连字符。 */
    internal fun splitCodePrefix(rawTitle: String, code: String): Pair<String, String> {
        val trimmed = rawTitle.trim()
        val cleanCode = code.trim()
        if (cleanCode.isEmpty() || !trimmed.startsWith(cleanCode, ignoreCase = true)) {
            return "" to trimmed
        }
        val after = trimmed.substring(cleanCode.length)
        val sepLen = after.takeWhile { it == ' ' || it == '　' || it == ':' || it == '：' || it == '/' }.length
        val body = after.substring(sepLen).trim()
        if (body.isEmpty()) return "" to trimmed
        return trimmed.substring(0, cleanCode.length + sepLen) to body
    }

    internal fun detectSourceLang(text: String): String = when {
        JAPANESE_KANA_REGEX.containsMatchIn(text) -> "ja"
        KOREAN_HANGUL_REGEX.containsMatchIn(text) -> "ko"
        else -> "en"
    }

    internal fun parseGoogleGtxResponse(rawJson: String): String {
        val root = runCatching { JSONArray(rawJson) }.getOrNull() ?: return ""
        val segments = root.optJSONArray(0) ?: return ""
        val sb = StringBuilder()
        for (i in 0 until segments.length()) {
            val pair = segments.optJSONArray(i) ?: continue
            val chunk = pair.optString(0)
            if (chunk.isNotEmpty()) sb.append(chunk)
        }
        return sb.toString().trim()
    }

    internal fun parseMyMemoryResponse(rawJson: String): String {
        val root = runCatching { JSONObject(rawJson) }.getOrNull() ?: return ""
        if (root.optInt("responseStatus", 0) != 200) return ""
        val text = root.optJSONObject("responseData")?.optString("translatedText").orEmpty().trim()
        if (text.isEmpty() || text.contains("MYMEMORY WARNING", ignoreCase = true)) return ""
        return text
    }

    internal fun buildAiTitleRequestPayload(model: String, titles: List<String>): String {
        val systemPrompt = buildString {
            appendLine("你是专业的影视标题翻译助手。")
            appendLine("请将输入的 JSON 对象中 items 数组里的每条外文标题，自然、准确、简洁地翻译为简体中文。")
            appendLine("要求：")
            appendLine("1. 保持数组长度和顺序与输入严格一致。")
            appendLine("2. 保留番号、英文缩写、专有品牌名与清晰度标记，不要添加多余解释。")
            appendLine("3. 只输出严格合法的 JSON 对象，格式为 {\"items\":[\"译文1\",\"译文2\"]}，不要包含 Markdown 代码块。")
        }.trim()
        val userPayload = JSONObject().put("items", JSONArray(titles)).toString()
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", systemPrompt))
            .put(JSONObject().put("role", "user").put("content", userPayload))
        return JSONObject()
            .put("model", model.trim())
            .put("temperature", 0.2)
            .put("messages", messages)
            .toString()
    }

    private suspend fun putCacheEntries(entries: Map<String, String>) {
        if (entries.isEmpty()) return
        cacheLock.withLock {
            synchronized(inflightLock) {
                ensureLoadedLocked()
                entries.forEach { (k, v) ->
                    val ck = k.trim()
                    val cv = v.trim()
                    if (ck.isNotEmpty() && cv.isNotEmpty()) cacheMap[ck] = cv
                }
                persistCacheLocked()
            }
            cacheRevision += 1
        }
    }

    /** 翻译单条标题；已缓存直接返回，否则按「AI 接口 → Google GTX → MyMemory」顺序尝试。 */
    suspend fun translateTitle(
        rawTitle: String,
        code: String = "",
        config: AiSubtitleConfig = AiSubtitlePrefs.load(),
    ): String? {
        val clean = rawTitle.trim()
        if (clean.isEmpty()) return null
        getCached(clean)?.let { return it }
        if (!needsTranslation(clean, code)) return clean
        val map = translateItems(listOf(clean to code), config)
        return map[clean]
    }

    /** 批量翻译多条 `(title, code)`，自动跳过已缓存及纯中文条目；返回本次新翻译的条目映射。 */
    suspend fun translateItems(
        entries: List<Pair<String, String>>,
        config: AiSubtitleConfig = AiSubtitlePrefs.load(),
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val pending = entries
            .map { (t, c) -> t.trim() to c.trim() }
            .filter { (t, c) -> t.isNotEmpty() && getCached(t) == null && needsTranslation(t, c) }
            .distinctBy { it.first }
        if (pending.isEmpty()) return@withContext emptyMap()

        val result = LinkedHashMap<String, String>()
        val remaining = mutableListOf<Pair<String, String>>()

        // 1. 若已配置 AI 接口，优先批量走 AI 翻译（节省请求次数、日译中准确度最高）
        if (config.isConfigured) {
            for (chunk in pending.chunked(AI_BATCH_SIZE)) {
                val splitPairs = chunk.map { (t, c) -> splitCodePrefix(t, c) }
                val bodies = splitPairs.map { it.second }
                val translatedBodies = runCatching { translateBatchWithAi(config, bodies) }
                    .onFailure { if (it is CancellationException) throw it }
                    .getOrNull()
                if (translatedBodies != null && translatedBodies.size == chunk.size) {
                    chunk.forEachIndexed { idx, (raw, _) ->
                        val out = translatedBodies[idx].trim()
                        if (out.isNotEmpty()) {
                            val combined = (splitPairs[idx].first + out).trim()
                            result[raw] = combined
                        } else {
                            remaining += chunk[idx]
                        }
                    }
                } else {
                    remaining += chunk
                }
            }
        } else {
            remaining += pending
        }

        // 2. 未配置 AI 或 AI 失败的条目，并发回退免费公开翻译接口
        if (remaining.isNotEmpty()) {
            val sem = Semaphore(FREE_CONCURRENCY)
            val freeResults = coroutineScope {
                remaining.map { (raw, code) ->
                    async {
                        sem.withPermit {
                            val (prefix, body) = splitCodePrefix(raw, code)
                            val out = translateWithFreeApis(body)
                            if (out.isNotEmpty()) raw to (prefix + out).trim() else null
                        }
                    }
                }.awaitAll()
            }
            freeResults.filterNotNull().forEach { (raw, translated) ->
                result[raw] = translated
            }
        }

        if (result.isNotEmpty()) {
            putCacheEntries(result)
        }
        result
    }

    private suspend fun translateBatchWithAi(
        config: AiSubtitleConfig,
        bodies: List<String>,
    ): List<String> {
        val url = AiSubtitleTranslator.normalizeChatCompletionsUrl(config.baseUrl)
        val payload = buildAiTitleRequestPayload(config.model, bodies).toRequestBody(jsonMediaType)
        val reqBuilder = Request.Builder()
            .url(url)
            .post(payload)
            .header("Accept", "application/json")
        if (config.apiKey.isNotBlank()) {
            reqBuilder.header("Authorization", "Bearer ${config.apiKey.trim()}")
        }
        val bodyText = CancellableHttp.use(aiClient.newCall(reqBuilder.build())) { res, _ ->
            if (!res.isSuccessful) error("AI HTTP ${res.code}")
            res.body?.string().orEmpty()
        }
        val root = JSONObject(bodyText)
        val content = root.optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content")
            .orEmpty()
        if (content.isBlank()) error("AI 返回为空")
        return AiSubtitleTranslator.parseTranslationResponse(content, bodies.size)
    }

    private suspend fun translateWithFreeApis(text: String): String {
        val clean = text.trim()
        if (clean.isEmpty()) return ""
        val sl = detectSourceLang(clean)
        val encoded = URLEncoder.encode(clean, "UTF-8")

        // 优先 Google GTX 公开接口
        val gtxUrl = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=$sl&tl=zh-CN&dt=t&q=$encoded"
        val gtxOut = runCatching {
            val req = Request.Builder()
                .url(gtxUrl)
                .header("Accept", "application/json")
                .build()
            CancellableHttp.use(freeFastClient.newCall(req)) { res, _ ->
                if (!res.isSuccessful) "" else parseGoogleGtxResponse(res.body?.string().orEmpty())
            }
        }.onFailure { if (it is CancellationException) throw it }.getOrDefault("")
        if (gtxOut.isNotEmpty() && !gtxOut.equals(clean, ignoreCase = true)) {
            return gtxOut
        }

        // 兜底 MyMemory 公开免费接口
        val mmUrl = "https://api.mymemory.translated.net/get?q=$encoded&langpair=$sl|zh-CN"
        val mmOut = runCatching {
            val req = Request.Builder()
                .url(mmUrl)
                .header("Accept", "application/json")
                .build()
            CancellableHttp.use(freeFallbackClient.newCall(req)) { res, _ ->
                if (!res.isSuccessful) "" else parseMyMemoryResponse(res.body?.string().orEmpty())
            }
        }.onFailure { if (it is CancellationException) throw it }.getOrDefault("")
        return mmOut
    }

    fun clearCache() {
        synchronized(inflightLock) {
            cacheMap.clear()
            loadedFromPrefs = true
            runCatching { ResourceSourcePrefs.saveExtTitleCacheJson("") }
        }
        cacheRevision += 1
    }
}
