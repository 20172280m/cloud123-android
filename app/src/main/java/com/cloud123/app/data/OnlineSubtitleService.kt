package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.core.OnlineSubtitleConfig
import com.cloud123.app.data.guangya.GuangyaHashes
import com.github.junrar.Archive
import com.github.junrar.exception.RarException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.net.URI
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import java.util.zip.ZipInputStream

enum class OnlineSubtitleSource(val id: String, val label: String) {
    PIKPAK("pikpak", "PikPak"),
    THUNDER("thunder", "迅雷"),
    SUBHD("subhd", "SubHD"),
    ASSRT("assrt", "伪射手"),
}

data class OnlineSubtitleCandidate(
    val id: String,
    val source: OnlineSubtitleSource,
    val title: String,
    val format: String,
    val language: String,
    val isHashMatch: Boolean = false,
    val detailText: String = "",
    val downloadUrl: String = "",
    val assrtId: String = "",
    val subhdId: String = "",
)

data class ExtractedSubtitleEntry(
    val entryName: String,
    val format: String,
    val utf8Bytes: ByteArray,
)

sealed interface OnlineSubtitleDownloadResult {
    data class Single(
        val fileName: String,
        val format: String,
        val utf8Bytes: ByteArray,
    ) : OnlineSubtitleDownloadResult

    data class ArchiveChoices(
        val archiveName: String,
        val entries: List<ExtractedSubtitleEntry>,
    ) : OnlineSubtitleDownloadResult
}

data class OnlineSubtitleSearchResult(
    val items: List<OnlineSubtitleCandidate>,
    val computedCid: String = "",
    val warnings: List<String> = emptyList(),
)

/**
 * 基于 https://github.com/91270/MeiamSubtitles 的在线字幕搜索与校验引擎：
 * - 迅雷（Thunder）：免 Token，使用 `api-shoulei-ssl.xunlei.com/oracle/subtitle` 并复用 GuangyaHashes 的 60KB Range CID 做精确哈希匹配。
 * - 伪射手（Assrt.net）：需用户自备 API Token，支持 `.srt`/`.ass`/`.ssa`/`.vtt` 直链及 `.zip` 压缩包原生解压。
 * - 老射手（Shooter）：上游已因接口失效移除，不再接入。
 */
object OnlineSubtitleService {
    internal const val THUNDER_SEARCH_URL = "https://api-shoulei-ssl.xunlei.com/oracle/subtitle"
    internal const val ASSRT_BASE_URL = "https://api.assrt.net/v1"
    private const val BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private const val ASSRT_REFERER = "https://assrt.net/"
    private const val MAX_DOWNLOAD_BYTES = 15 * 1024 * 1024
    private const val MAX_ARCHIVE_ENTRIES = 60
    private const val MAX_ARCHIVE_TOTAL_BYTES = 16 * 1024 * 1024
    private const val MAX_SINGLE_SUB_BYTES = 4 * 1024 * 1024
    private const val MAX_JSON_BYTES = 2 * 1024 * 1024
    private const val MAX_REDIRECTS = 6

    private val SUPPORTED_FORMATS = setOf("srt", "ass", "ssa", "vtt")
    private val FORMAT_TOKEN_REGEX = Regex("(?<![a-z0-9])(ass|ssa|vtt|srt)(?![a-z0-9])", RegexOption.IGNORE_CASE)
    private val GB18030: Charset by lazy { Charset.forName("GB18030") }

    /** 提取更干净的默认搜索词（去扩展名）。 */
    fun defaultQueryFromFileName(fileName: String): String {
        val trimmed = fileName.trim()
        val lastDot = trimmed.lastIndexOf('.')
        val base = if (lastDot > 0) trimmed.substring(0, lastDot) else trimmed
        return base.trim()
    }

    fun normalizeFormat(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim().lowercase(Locale.ROOT).trimStart('.')
        return cleaned.takeIf { it in SUPPORTED_FORMATS }
    }

    fun extractFormat(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val lower = text.lowercase(Locale.ROOT)
        // 先匹配结尾扩展名，再按词边界匹配格式标识，避免将 Glass / Classic 误判为 ass
        val dotExt = lower.substringAfterLast('.', "").takeIf { it in SUPPORTED_FORMATS }
        if (dotExt != null) return dotExt
        val tokens = FORMAT_TOKEN_REGEX.findAll(lower).map { it.groupValues[1] }.toSet()
        return when {
            "ass" in tokens -> "ass"
            "ssa" in tokens -> "ssa"
            "vtt" in tokens -> "vtt"
            "srt" in tokens -> "srt"
            else -> null
        }
    }

    /** 并行检索已启用的字幕源；单一来源失败不会隐藏其他来源结果。 */
    suspend fun searchAll(
        query: String,
        config: OnlineSubtitleConfig,
        videoUrl: String = "",
        fileSize: Long = 0L,
        thunderSearchUrl: String = THUNDER_SEARCH_URL,
        assrtBaseUrl: String = ASSRT_BASE_URL,
        client: OkHttpClient = AppGraph.http,
        pikpakFetcher: (suspend () -> List<OnlineSubtitleCandidate>)? = null,
        videoRequestHeaders: Map<String, String> = emptyMap(),
    ): OnlineSubtitleSearchResult = withContext(Dispatchers.IO) {
        val trimmedQuery = query.trim()
        val runPikPak = pikpakFetcher != null
        if (trimmedQuery.isEmpty() && !runPikPak) {
            return@withContext OnlineSubtitleSearchResult(emptyList(), warnings = listOf("请输入搜索关键词"))
        }
        val runThunder = trimmedQuery.isNotEmpty() && config.thunderEnabled
        val runSubhd = trimmedQuery.isNotEmpty() && config.subhdEnabled
        val runAssrt = trimmedQuery.isNotEmpty() && config.assrtEnabled && config.isAssrtConfigured
        val warnings = mutableListOf<String>()
        if (!runPikPak && !runThunder && !runSubhd && !runAssrt) {
            return@withContext OnlineSubtitleSearchResult(
                items = emptyList(),
                warnings = if (config.assrtEnabled && !config.isAssrtConfigured) {
                    listOf("伪射手未配置 API Token（可在「播放设置 → 在线字幕搜索」填写）")
                } else {
                    listOf("请先启用至少一个在线字幕源")
                },
            )
        }

        coroutineScope {
            val pikpakDeferred = pikpakFetcher?.let { fetcher ->
                async {
                    try {
                        fetcher() to null
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (err: Exception) {
                        emptyList<OnlineSubtitleCandidate>() to "PikPak 官方字幕查询失败：${err.message ?: "网络异常"}"
                    }
                }
            }

            val cidDeferred = if (runThunder) {
                async { computeVideoCidCancellable(videoUrl, fileSize, client, videoRequestHeaders) }
            } else null

            val thunderDeferred = if (runThunder) {
                async {
                    try {
                        searchThunderEntries(trimmedQuery, thunderSearchUrl, client) to null
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (err: Exception) {
                        emptyList<Pair<OnlineSubtitleCandidate, String>>() to "迅雷搜索失败：${err.message ?: "网络异常"}"
                    }
                }
            } else null

            val subhdDeferred = if (runSubhd) {
                async {
                    try {
                        SubhdSubtitleService.search(
                            query = trimmedQuery,
                            domain = config.subhdDomain,
                            cookie = config.subhdCookie,
                            client = client,
                        ) to null
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (err: Exception) {
                        emptyList<OnlineSubtitleCandidate>() to "SubHD 搜索失败：${err.message ?: "网络异常"}"
                    }
                }
            } else null

            val assrtDeferred = if (runAssrt) {
                async {
                    try {
                        searchAssrt(trimmedQuery, config.assrtApiToken, assrtBaseUrl, client) to null
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (err: Exception) {
                        emptyList<OnlineSubtitleCandidate>() to "伪射手搜索失败：${err.message ?: "网络异常"}"
                    }
                }
            } else null

            val pikpakPair = pikpakDeferred?.await()
            val computedCid = cidDeferred?.await().orEmpty()
            val thunderPair = thunderDeferred?.await()
            val subhdPair = subhdDeferred?.await()
            val assrtPair = assrtDeferred?.await()
            pikpakPair?.second?.let { warnings += it }
            thunderPair?.second?.let { warnings += it }
            subhdPair?.second?.let { warnings += it }
            assrtPair?.second?.let { warnings += it }

            val thunderItems = thunderPair?.first.orEmpty()
                .map { (candidate, itemCid) ->
                    val hashMatch = computedCid.isNotEmpty() && itemCid.equals(computedCid, ignoreCase = true)
                    if (hashMatch) candidate.copy(isHashMatch = true) else candidate
                }
                .sortedWith(
                    compareByDescending<OnlineSubtitleCandidate> { it.isHashMatch }
                        .thenByDescending { it.language.contains("简体") },
                )
                .take(20)

            val combined = buildList {
                addAll(pikpakPair?.first.orEmpty())
                addAll(thunderItems)
                addAll(subhdPair?.first.orEmpty())
                addAll(assrtPair?.first.orEmpty())
            }.sortedWith(
                compareByDescending<OnlineSubtitleCandidate> { it.isHashMatch }
                    .thenByDescending { it.language.contains("简体") || it.language.contains("简中") }
                    .thenByDescending {
                        it.language.contains("繁体") || it.language.contains("繁中") ||
                            it.language.contains("双语") || it.language.contains("中")
                    }
                    .thenBy { sourceOrder(it.source) },
            )

            OnlineSubtitleSearchResult(
                items = combined,
                computedCid = computedCid,
                warnings = warnings,
            )
        }
    }

    private fun sourceOrder(source: OnlineSubtitleSource): Int = when (source) {
        OnlineSubtitleSource.PIKPAK -> 0
        OnlineSubtitleSource.THUNDER -> 1
        OnlineSubtitleSource.SUBHD -> 2
        OnlineSubtitleSource.ASSRT -> 3
    }

    private suspend fun computeVideoCidCancellable(
        videoUrl: String,
        fileSize: Long,
        client: OkHttpClient,
        headers: Map<String, String> = emptyMap(),
    ): String {
        val url = videoUrl.trim()
        if (url.isEmpty()) return ""
        return try {
            when {
                url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true) -> {
                    if (fileSize <= 0L) "" else computeRemoteCidCancellable(url, fileSize, client, headers)
                }
                url.startsWith("file://", ignoreCase = true) -> {
                    val file = File(URI(url))
                    if (!file.isFile) "" else computeLocalFileCid(file)
                }
                else -> ""
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            ""
        }
    }

    private suspend fun computeRemoteCidCancellable(
        videoUrl: String,
        fileSize: Long,
        client: OkHttpClient,
        headers: Map<String, String> = emptyMap(),
    ): String {
        val ranges = GuangyaHashes.cidRangesFor(fileSize)
        if (ranges.isEmpty()) return ""
        val buffers = ArrayList<ByteArray>(ranges.size)
        for (range in ranges) {
            val start = range.first
            val endInclusive = range.last
            val req = Request.Builder()
                .url(videoUrl)
                .apply {
                    headers.forEach { (k, v) -> if (k.isNotBlank() && v.isNotBlank()) header(k, v) }
                }
                .header("Range", "bytes=$start-$endInclusive")
                .build()
            val expectedLen = (endInclusive - start + 1).toInt()
            val chunk = CancellableHttp.use(client.newCall(req)) { res, _ ->
                if (res.code == 206) {
                    val bytes = readBoundedStream(res.body?.byteStream(), expectedLen + 1)
                    if (bytes.size != expectedLen) error("Range 字节数不符")
                    bytes
                } else if (res.code == 200 && start == 0L && fileSize < 61_440L) {
                    val bytes = readBoundedStream(res.body?.byteStream(), expectedLen + 1)
                    if (bytes.size != expectedLen) error("文件字节数不符")
                    bytes
                } else {
                    error("服务端不支持 Range（HTTP ${res.code}）")
                }
            }
            buffers += chunk
        }
        var cursor = 0
        return GuangyaHashes.computeCidFromRanges(fileSize) { _, _ -> buffers[cursor++] }
    }

    /** 迅雷 CID 采样（与 GuangyaHashes.computeCidFromRanges 完全相同：首/中/尾各 20KB）。 */
    fun computeVideoCid(
        videoUrl: String,
        fileSize: Long,
        client: OkHttpClient = AppGraph.http,
    ): String {
        val url = videoUrl.trim()
        if (url.isEmpty()) return ""
        return runCatching {
            when {
                url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true) -> {
                    if (fileSize <= 0L) return ""
                    computeRemoteCid(url, fileSize, client)
                }
                url.startsWith("file://", ignoreCase = true) -> {
                    val file = File(URI(url))
                    if (!file.isFile) return ""
                    computeLocalFileCid(file)
                }
                else -> ""
            }
        }.getOrDefault("")
    }

    private fun computeRemoteCid(videoUrl: String, fileSize: Long, client: OkHttpClient): String {
        val ranges = GuangyaHashes.cidRangesFor(fileSize)
        if (ranges.isEmpty()) return ""
        return GuangyaHashes.computeCidFromRanges(fileSize) { start, endInclusive ->
            val req = Request.Builder()
                .url(videoUrl)
                .header("Range", "bytes=$start-$endInclusive")
                .build()
            client.newCall(req).execute().use { res ->
                val expectedLen = (endInclusive - start + 1).toInt()
                if (res.code == 206) {
                    val bytes = readBoundedStream(res.body?.byteStream(), expectedLen + 1)
                    if (bytes.size != expectedLen) error("Range 字节数不符")
                    bytes
                } else if (res.code == 200 && start == 0L && fileSize < 61_440L) {
                    val bytes = readBoundedStream(res.body?.byteStream(), expectedLen + 1)
                    if (bytes.size != expectedLen) error("文件字节数不符")
                    bytes
                } else {
                    error("服务端不支持 Range（HTTP ${res.code}）")
                }
            }
        }
    }

    private fun computeLocalFileCid(file: File): String {
        val fileSize = file.length()
        if (fileSize <= 0L) return ""
        RandomAccessFile(file, "r").use { raf ->
            return GuangyaHashes.computeCidFromRanges(fileSize) { start, endInclusive ->
                val len = (endInclusive - start + 1).toInt()
                val buf = ByteArray(len)
                raf.seek(start)
                raf.readFully(buf)
                buf
            }
        }
    }

    private suspend fun searchThunderEntries(
        query: String,
        baseUrl: String = THUNDER_SEARCH_URL,
        client: OkHttpClient = AppGraph.http,
    ): List<Pair<OnlineSubtitleCandidate, String>> {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val req = Request.Builder()
            .url("$baseUrl?name=$encoded")
            .header("User-Agent", BROWSER_UA)
            .build()
        return CancellableHttp.use(client.newCall(req)) { res, _ ->
            if (!res.isSuccessful) error("HTTP ${res.code}")
            val body = String(readBoundedStream(res.body?.byteStream(), MAX_JSON_BYTES), Charsets.UTF_8)
            parseThunderEntries(body)
        }
    }

    internal suspend fun searchThunder(
        query: String,
        cid: String,
        baseUrl: String = THUNDER_SEARCH_URL,
        client: OkHttpClient = AppGraph.http,
    ): List<OnlineSubtitleCandidate> {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val req = Request.Builder()
            .url("$baseUrl?name=$encoded")
            .header("User-Agent", BROWSER_UA)
            .build()
        return CancellableHttp.use(client.newCall(req)) { res, _ ->
            if (!res.isSuccessful) error("HTTP ${res.code}")
            val body = String(readBoundedStream(res.body?.byteStream(), MAX_JSON_BYTES), Charsets.UTF_8)
            parseThunderResponse(body, cid)
        }
    }

    private fun parseThunderEntries(json: String): List<Pair<OnlineSubtitleCandidate, String>> {
        val root = JSONObject(json)
        val data = root.optJSONArray("data") ?: return emptyList()
        val seenUrls = HashSet<String>()
        val results = mutableListOf<Pair<OnlineSubtitleCandidate, String>>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val name = item.optString("name").trim()
            val url = item.optString("url").trim()
            val format = normalizeFormat(item.optString("ext")) ?: continue
            if (name.isEmpty() || url.isEmpty()) continue
            if (!seenUrls.add(url.lowercase(Locale.ROOT))) continue

            val itemCid = item.optString("cid").trim()
            val langsArray = item.optJSONArray("languages")
            val languages = buildList {
                if (langsArray != null) {
                    for (j in 0 until langsArray.length()) {
                        langsArray.optString(j).trim().takeIf { it.isNotEmpty() }?.let(::add)
                    }
                }
            }
            val langLabel = languages.joinToString("/").ifBlank { "未知语言" }
            val extra = item.optString("extra_name").trim()
            val detail = extra.takeIf { it.isNotEmpty() && it != name }.orEmpty()
            results += OnlineSubtitleCandidate(
                id = "thunder:${url.hashCode()}:$i",
                source = OnlineSubtitleSource.THUNDER,
                title = name,
                format = format,
                language = langLabel,
                isHashMatch = false,
                detailText = detail,
                downloadUrl = url,
            ) to itemCid
        }
        return results
    }

    internal fun parseThunderResponse(json: String, cid: String): List<OnlineSubtitleCandidate> =
        parseThunderEntries(json)
            .map { (candidate, itemCid) ->
                if (cid.isNotEmpty() && itemCid.equals(cid, ignoreCase = true)) {
                    candidate.copy(isHashMatch = true)
                } else {
                    candidate
                }
            }
            .sortedWith(
                compareByDescending<OnlineSubtitleCandidate> { it.isHashMatch }
                    .thenByDescending { it.language.contains("简体") },
            )
            .take(20)

    internal suspend fun searchAssrt(
        query: String,
        token: String,
        baseUrl: String = ASSRT_BASE_URL,
        client: OkHttpClient = AppGraph.http,
    ): List<OnlineSubtitleCandidate> {
        val trimmedToken = token.trim()
        if (trimmedToken.isEmpty()) return emptyList()
        val encToken = URLEncoder.encode(trimmedToken, Charsets.UTF_8.name())
        val encQuery = URLEncoder.encode(query, Charsets.UTF_8.name())
        val url = "${baseUrl.trimEnd('/')}/sub/search?token=$encToken&q=$encQuery&is_file=1&cnt=15"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", BROWSER_UA)
            .build()
        return CancellableHttp.use(client.newCall(req)) { res, _ ->
            if (!res.isSuccessful) error("HTTP ${res.code}")
            val body = String(readBoundedStream(res.body?.byteStream(), MAX_JSON_BYTES), Charsets.UTF_8)
            parseAssrtSearchResponse(body)
        }
    }

    internal fun parseAssrtSearchResponse(json: String): List<OnlineSubtitleCandidate> {
        val root = JSONObject(json)
        val status = root.optInt("status", -1)
        if (status != 0) {
            val errmsg = root.optString("errmsg").trim()
            if (status == 20001 || errmsg.contains("token", ignoreCase = true)) {
                error("API Token 无效或无权限")
            }
            if (status == 20900 || errmsg.contains("no result", ignoreCase = true)) return emptyList()
            error(errmsg.ifBlank { "接口错误（status=$status）" })
        }
        val list = root.optJSONObject("sub")?.optJSONArray("subs") ?: return emptyList()
        val seenIds = HashSet<String>()
        val out = mutableListOf<OnlineSubtitleCandidate>()
        for (i in 0 until list.length()) {
            val item = list.optJSONObject(i) ?: continue
            val rawId = item.opt("id")?.toString()?.trim().orEmpty()
            if (rawId.isEmpty() || rawId == "null") continue
            if (!seenIds.add(rawId)) continue
            val nativeName = item.optString("native_name").trim()
            val videoName = item.optString("videoname").trim()
            val subtype = item.optString("subtype").trim()
            val format = extractFormat(subtype) ?: extractFormat(nativeName) ?: "srt"
            val langDesc = item.optJSONObject("lang")?.optString("desc")?.trim().orEmpty().ifBlank { "中文" }
            val title = nativeName.ifBlank { videoName }.ifBlank { "字幕 #$rawId" }
            val detail = videoName.takeIf { it.isNotEmpty() && it != title }?.let { "适配 $it" }.orEmpty()
            out += OnlineSubtitleCandidate(
                id = "assrt:$rawId",
                source = OnlineSubtitleSource.ASSRT,
                title = title,
                format = format,
                language = langDesc,
                isHashMatch = false,
                detailText = detail,
                assrtId = rawId,
            )
        }
        return out
    }

    suspend fun testAssrtToken(
        token: String,
        baseUrl: String = ASSRT_BASE_URL,
        client: OkHttpClient = AppGraph.http,
    ): String = withContext(Dispatchers.IO) {
        val trimmed = token.trim()
        require(trimmed.isNotEmpty()) { "请先填写 Assrt API Token" }
        val encToken = URLEncoder.encode(trimmed, Charsets.UTF_8.name())
        val url = "${baseUrl.trimEnd('/')}/sub/search?token=$encToken&q=hello&cnt=1"
        val req = Request.Builder().url(url).header("User-Agent", BROWSER_UA).build()
        CancellableHttp.use(client.newCall(req)) { res, _ ->
            if (!res.isSuccessful) error("HTTP ${res.code}")
            val body = String(readBoundedStream(res.body?.byteStream(), MAX_JSON_BYTES), Charsets.UTF_8)
            val root = JSONObject(body)
            val status = root.optInt("status", -1)
            if (status != 0) {
                val errmsg = root.optString("errmsg").trim()
                error(errmsg.ifBlank { "Token 校验失败（status=$status）" })
            }
            val count = root.optJSONObject("sub")?.optJSONArray("subs")?.length() ?: 0
            "连接成功（伪射手返回 $count 条测试结果）"
        }
    }

    suspend fun downloadSubtitle(
        candidate: OnlineSubtitleCandidate,
        assrtToken: String = "",
        assrtBaseUrl: String = ASSRT_BASE_URL,
        client: OkHttpClient = AppGraph.http,
    ): OnlineSubtitleDownloadResult = withContext(Dispatchers.IO) {
        when (candidate.source) {
            OnlineSubtitleSource.PIKPAK,
            OnlineSubtitleSource.THUNDER,
            -> downloadDirectSubtitle(candidate, client)
            OnlineSubtitleSource.SUBHD -> error("SubHD 下载需在内置页面中点击下载并完成验证")
            OnlineSubtitleSource.ASSRT -> {
                val trimmedToken = assrtToken.trim()
                require(trimmedToken.isNotEmpty()) { "请先在「播放设置 → 在线字幕搜索」配置 Assrt API Token" }
                val encToken = URLEncoder.encode(trimmedToken, Charsets.UTF_8.name())
                val encId = URLEncoder.encode(candidate.assrtId, Charsets.UTF_8.name())
                val detailUrl = "${assrtBaseUrl.trimEnd('/')}/sub/detail?token=$encToken&id=$encId"
                val detailReq = Request.Builder().url(detailUrl).header("User-Agent", BROWSER_UA).build()
                val (downloadUrl, remoteFileName) = CancellableHttp.use(client.newCall(detailReq)) { res, _ ->
                    if (!res.isSuccessful) error("获取字幕详情失败（HTTP ${res.code}）")
                    val body = String(readBoundedStream(res.body?.byteStream(), MAX_JSON_BYTES), Charsets.UTF_8)
                    parseAssrtDetailResponse(body)
                }
                val (payload, contentType) = downloadWithManualRedirects(downloadUrl, client)
                parseDownloadedPayload(payload, remoteFileName, candidate.title, candidate.format, contentType)
            }
        }
    }

    /** 统一处理已下载的字幕字节流（支持单文件直解与 ZIP / RAR / 7Z 压缩包本地解压）。 */
    internal fun parseDownloadedPayload(
        payload: ByteArray,
        remoteFileName: String,
        fallbackTitle: String,
        fallbackFormat: String,
        contentType: String?,
    ): OnlineSubtitleDownloadResult {
        val directFormat = extractFormat(remoteFileName)
        val lowerName = remoteFileName.lowercase(Locale.ROOT)
        return when {
            directFormat != null && !isZipBytes(payload) && !isRarBytes(payload) && !isSevenZipBytes(payload) -> {
                val utf8 = validateAndConvertToUtf8(payload, directFormat, contentType)
                OnlineSubtitleDownloadResult.Single(
                    fileName = ensureExtension(remoteFileName.ifBlank { fallbackTitle }, directFormat),
                    format = directFormat,
                    utf8Bytes = utf8,
                )
            }
            isRarBytes(payload) || lowerName.endsWith(".rar") -> {
                val entries = extractSubtitlesFromRar(payload)
                wrapArchiveEntries("RAR", entries, remoteFileName, fallbackTitle)
            }
            isSevenZipBytes(payload) || lowerName.endsWith(".7z") -> {
                val entries = extractSubtitlesFromSevenZip(payload)
                wrapArchiveEntries("7Z", entries, remoteFileName, fallbackTitle)
            }
            isZipBytes(payload) || lowerName.endsWith(".zip") -> {
                val entries = extractSubtitlesFromZip(payload)
                wrapArchiveEntries("ZIP", entries, remoteFileName, fallbackTitle)
            }
            else -> {
                val fallbackFmt = normalizeFormat(fallbackFormat) ?: "srt"
                val utf8 = validateAndConvertToUtf8(payload, fallbackFmt, contentType)
                OnlineSubtitleDownloadResult.Single(
                    fileName = ensureExtension(remoteFileName.ifBlank { fallbackTitle }, fallbackFmt),
                    format = fallbackFmt,
                    utf8Bytes = utf8,
                )
            }
        }
    }

    private fun wrapArchiveEntries(
        archiveLabel: String,
        entries: List<ExtractedSubtitleEntry>,
        remoteFileName: String,
        fallbackTitle: String,
    ): OnlineSubtitleDownloadResult {
        if (entries.isEmpty()) error("$archiveLabel 压缩包内未找到受支持的 .srt / .ass / .ssa / .vtt 字幕")
        return if (entries.size == 1) {
            val only = entries.first()
            OnlineSubtitleDownloadResult.Single(
                fileName = ensureExtension(only.entryName.substringAfterLast('/'), only.format),
                format = only.format,
                utf8Bytes = only.utf8Bytes,
            )
        } else {
            OnlineSubtitleDownloadResult.ArchiveChoices(
                archiveName = remoteFileName.ifBlank { fallbackTitle },
                entries = entries,
            )
        }
    }

    private suspend fun downloadDirectSubtitle(
        candidate: OnlineSubtitleCandidate,
        client: OkHttpClient,
    ): OnlineSubtitleDownloadResult.Single {
        val req = Request.Builder()
            .url(candidate.downloadUrl)
            .header("User-Agent", BROWSER_UA)
            .build()
        return CancellableHttp.use(client.newCall(req)) { res, _ ->
            if (!res.isSuccessful) error("下载字幕失败（HTTP ${res.code}）")
            val bytes = readBoundedStream(res.body?.byteStream(), MAX_DOWNLOAD_BYTES)
            val format = normalizeFormat(candidate.format) ?: "srt"
            val utf8 = validateAndConvertToUtf8(bytes, format, res.header("Content-Type"))
            val fileName = ensureExtension(candidate.title, format)
            OnlineSubtitleDownloadResult.Single(fileName = fileName, format = format, utf8Bytes = utf8)
        }
    }

    internal fun parseAssrtDetailResponse(json: String): Pair<String, String> {
        val root = JSONObject(json)
        val status = root.optInt("status", -1)
        if (status != 0) {
            val errmsg = root.optString("errmsg").trim()
            error(errmsg.ifBlank { "伪射手详情接口错误（status=$status）" })
        }
        val firstSub = root.optJSONObject("sub")?.optJSONArray("subs")?.optJSONObject(0)
            ?: error("API 响应中未找到字幕下载地址")
        val url = firstSub.optString("url").trim()
        if (url.isEmpty()) error("API 响应中字幕下载地址为空")
        val filename = firstSub.optString("filename").trim()
        return url to filename
    }

    private suspend fun downloadWithManualRedirects(startUrl: String, client: OkHttpClient): Pair<ByteArray, String?> {
        val noRedirectClient = client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
        var currentUrl = startUrl
        repeat(MAX_REDIRECTS) {
            val req = Request.Builder()
                .url(currentUrl)
                .header("Connection", "close")
                .header("User-Agent", BROWSER_UA)
                .header("Referer", ASSRT_REFERER)
                .build()
            val outcome = CancellableHttp.use(noRedirectClient.newCall(req)) { res, _ ->
                if (res.code in setOf(301, 302, 303, 307, 308)) {
                    val location = res.header("Location")?.trim()
                        ?: error("字幕下载重定向缺少 Location")
                    URI(currentUrl).resolve(location).toString() to null
                } else {
                    if (!res.isSuccessful) error("下载字幕文件失败（HTTP ${res.code}）")
                    val bytes = readBoundedStream(res.body?.byteStream(), MAX_DOWNLOAD_BYTES)
                    null to (bytes to res.header("Content-Type"))
                }
            }
            if (outcome.second != null) return outcome.second!!
            currentUrl = outcome.first!!
        }
        error("字幕下载重定向次数过多")
    }

    internal fun extractSubtitlesFromZip(zipBytes: ByteArray): List<ExtractedSubtitleEntry> {
        val entries = mutableListOf<ExtractedSubtitleEntry>()
        var totalExtracted = 0
        var scannedEntries = 0
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            while (scannedEntries < MAX_ARCHIVE_ENTRIES) {
                val entry = zis.nextEntry ?: break
                scannedEntries += 1
                try {
                    if (entry.isDirectory) continue
                    val rawName = entry.name.replace('\\', '/')
                    if (rawName.contains("__MACOSX/") || rawName.substringAfterLast('/').startsWith("._")) continue
                    val format = extractFormat(rawName.substringAfterLast('/')) ?: continue
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        val read = zis.read(buf)
                        if (read <= 0) break
                        if (out.size() + read > MAX_SINGLE_SUB_BYTES || totalExtracted + read > MAX_ARCHIVE_TOTAL_BYTES) {
                            error("ZIP 内字幕文件过大，已停止解压")
                        }
                        out.write(buf, 0, read)
                        totalExtracted += read
                    }
                    val utf8 = runCatching {
                        validateAndConvertToUtf8(out.toByteArray(), format, null)
                    }.getOrNull() ?: continue
                    entries += ExtractedSubtitleEntry(
                        entryName = rawName.substringAfterLast('/').ifBlank { rawName },
                        format = format,
                        utf8Bytes = utf8,
                    )
                } finally {
                    zis.closeEntry()
                }
            }
        }
        return sortExtractedEntries(entries)
    }

    internal fun extractSubtitlesFromSevenZip(sevenZipBytes: ByteArray): List<ExtractedSubtitleEntry> {
        val tmp = File.createTempFile("sub7z_", ".7z")
        return try {
            tmp.writeBytes(sevenZipBytes)
            val entries = mutableListOf<ExtractedSubtitleEntry>()
            var totalExtracted = 0
            var scannedEntries = 0
            try {
                SevenZFile.builder().setFile(tmp).get().use { archive ->
                    while (scannedEntries < MAX_ARCHIVE_ENTRIES) {
                        val entry = archive.nextEntry ?: break
                        scannedEntries += 1
                        if (entry.isDirectory) continue
                        val rawName = entry.name.orEmpty().replace('\\', '/')
                        val leaf = rawName.substringAfterLast('/')
                        if (rawName.contains("__MACOSX/") || leaf.startsWith("._")) continue
                        val format = extractFormat(leaf) ?: continue
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (true) {
                            val read = archive.read(buf)
                            if (read <= 0) break
                            if (out.size() + read > MAX_SINGLE_SUB_BYTES || totalExtracted + read > MAX_ARCHIVE_TOTAL_BYTES) {
                                error("7Z 内字幕文件过大，已停止解压")
                            }
                            out.write(buf, 0, read)
                            totalExtracted += read
                        }
                        val utf8 = runCatching {
                            validateAndConvertToUtf8(out.toByteArray(), format, null)
                        }.getOrNull() ?: continue
                        entries += ExtractedSubtitleEntry(
                            entryName = leaf.ifBlank { rawName },
                            format = format,
                            utf8Bytes = utf8,
                        )
                    }
                }
            } catch (_: PasswordRequiredException) {
                error("该 7Z 压缩包已加密，暂不支持输入密码解压")
            }
            sortExtractedEntries(entries)
        } finally {
            tmp.delete()
        }
    }

    internal fun extractSubtitlesFromRar(rarBytes: ByteArray): List<ExtractedSubtitleEntry> {
        val tmp = File.createTempFile("subrar_", ".rar")
        return try {
            tmp.writeBytes(rarBytes)
            val entries = mutableListOf<ExtractedSubtitleEntry>()
            var totalExtracted = 0
            var scannedEntries = 0
            var sawEncrypted = false
            try {
                Archive(tmp).use { archive ->
                    if (archive.isEncrypted) {
                        error("该 RAR 压缩包已加密，暂不支持输入密码解压")
                    }
                    while (scannedEntries < MAX_ARCHIVE_ENTRIES) {
                        val header = archive.nextFileHeader() ?: break
                        scannedEntries += 1
                        if (header.isDirectory) continue
                        if (header.isEncrypted) {
                            sawEncrypted = true
                            continue
                        }
                        val rawName = header.fileName.orEmpty().replace('\\', '/')
                        val leaf = rawName.substringAfterLast('/')
                        if (rawName.contains("__MACOSX/") || leaf.startsWith("._")) continue
                        val format = extractFormat(leaf) ?: continue
                        val remaining = (MAX_ARCHIVE_TOTAL_BYTES - totalExtracted).coerceAtLeast(0)
                        val out = BoundedByteArrayOutputStream(minOf(MAX_SINGLE_SUB_BYTES, remaining), "RAR 内字幕文件过大，已停止解压")
                        archive.extractFile(header, out)
                        val rawBytes = out.toByteArray()
                        totalExtracted += rawBytes.size
                        val utf8 = runCatching {
                            validateAndConvertToUtf8(rawBytes, format, null)
                        }.getOrNull() ?: continue
                        entries += ExtractedSubtitleEntry(
                            entryName = leaf.ifBlank { rawName },
                            format = format,
                            utf8Bytes = utf8,
                        )
                    }
                }
            } catch (rarError: RarException) {
                error("RAR 解压失败：${rarError.message?.takeIf { it.isNotBlank() } ?: "文件可能已损坏或受密码保护"}")
            }
            if (entries.isEmpty() && sawEncrypted) {
                error("该 RAR 压缩包已加密，暂不支持输入密码解压")
            }
            sortExtractedEntries(entries)
        } finally {
            tmp.delete()
        }
    }

    private fun sortExtractedEntries(entries: List<ExtractedSubtitleEntry>): List<ExtractedSubtitleEntry> =
        entries.sortedByDescending { name ->
            val lower = name.entryName.lowercase(Locale.ROOT)
            when {
                "chs" in lower || "sc" in lower || "简" in lower -> 2
                "cht" in lower || "tc" in lower || "繁" in lower || "eng" in lower -> 1
                else -> 0
            }
        }

    private class BoundedByteArrayOutputStream(
        private val maxBytes: Int,
        private val overflowMessage: String,
    ) : OutputStream() {
        private val delegate = ByteArrayOutputStream()

        override fun write(b: Int) {
            if (delegate.size() + 1 > maxBytes) error(overflowMessage)
            delegate.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            if (delegate.size() + len > maxBytes) error(overflowMessage)
            delegate.write(b, off, len)
        }

        fun toByteArray(): ByteArray = delegate.toByteArray()
    }

    /**
     * 对齐 MeiamSubtitles/Shared/SubtitleContentValidator.cs：
     * 校验非压缩包 / 非 HTML / 非 JSON 错误页，按 BOM -> 严格 UTF-8 / UTF-16LE / UTF-16BE / GB18030 解码，
     * 并检查字幕关键特征后统一输出 UTF-8 字节。
     */
    internal fun validateAndConvertToUtf8(
        data: ByteArray,
        format: String,
        contentType: String?,
    ): ByteArray {
        if (data.size < 8) error("字幕内容为空或过短")
        if (isZipBytes(data) || isRarBytes(data) || isSevenZipBytes(data)) {
            error("返回内容是压缩包而非纯文本字幕")
        }
        val lowerType = contentType.orEmpty().lowercase(Locale.ROOT)
        if ("html" in lowerType || "json" in lowerType) {
            error("接口返回了错误页面而非字幕文件")
        }
        val normalizedFmt = normalizeFormat(format) ?: "srt"
        var sawErrorDoc = false
        for (sample in decodeSamples(data)) {
            val trimmed = sample.trimStart('\uFEFF', ' ', '\r', '\n', '\t')
            if (trimmed.startsWith("<") || trimmed.startsWith("{")) {
                sawErrorDoc = true
                continue
            }
            if (isValidSubtitleContent(trimmed, normalizedFmt)) {
                return trimmed.toByteArray(Charsets.UTF_8)
            }
            if (trimmed.startsWith("[")) {
                sawErrorDoc = true
            }
        }
        if (sawErrorDoc) error("接口返回了错误文档而非有效字幕")
        error("下载内容不是有效的 ${normalizedFmt.uppercase(Locale.ROOT)} 字幕")
    }

    private fun isValidSubtitleContent(sample: String, format: String): Boolean = when (format) {
        "srt" -> "-->" in sample
        "vtt" -> sample.startsWith("WEBVTT", ignoreCase = true) || "-->" in sample
        "ass", "ssa" -> sample.contains("[Script Info]", ignoreCase = true) ||
            sample.contains("Dialogue:", ignoreCase = true)
        else -> false
    }

    private fun decodeSamples(data: ByteArray): List<String> {
        if (data.size >= 2) {
            if (data[0] == 0xFF.toByte() && data[1] == 0xFE.toByte()) {
                return listOfNotNull(decodeStrict(data, Charsets.UTF_16LE))
            }
            if (data[0] == 0xFE.toByte() && data[1] == 0xFF.toByte()) {
                return listOfNotNull(decodeStrict(data, Charsets.UTF_16BE))
            }
        }
        if (data.size >= 3 && data[0] == 0xEF.toByte() && data[1] == 0xBB.toByte() && data[2] == 0xBF.toByte()) {
            return listOfNotNull(decodeStrict(data, Charsets.UTF_8))
        }
        return listOf(Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE, GB18030)
            .mapNotNull { decodeStrict(data, it) }
    }

    private fun decodeStrict(data: ByteArray, charset: Charset): String? = runCatching {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(data))
            .toString()
    }.getOrNull()

    internal fun isZipBytes(data: ByteArray): Boolean =
        data.size >= 2 && data[0] == 'P'.code.toByte() && data[1] == 'K'.code.toByte()

    internal fun isRarBytes(data: ByteArray): Boolean =
        data.size >= 7 &&
            data[0] == 'R'.code.toByte() &&
            data[1] == 'a'.code.toByte() &&
            data[2] == 'r'.code.toByte() &&
            data[3] == '!'.code.toByte() &&
            data[4] == 0x1A.toByte() &&
            data[5] == 0x07.toByte()

    internal fun isSevenZipBytes(data: ByteArray): Boolean =
        data.size >= 6 &&
            data[0] == 0x37.toByte() &&
            data[1] == 0x7A.toByte() &&
            data[2] == 0xBC.toByte() &&
            data[3] == 0xAF.toByte() &&
            data[4] == 0x27.toByte() &&
            data[5] == 0x1C.toByte()

    private fun ensureExtension(name: String, format: String): String {
        val clean = name.trim().ifBlank { "online_subtitle" }
        val ext = ".$format"
        return if (clean.endsWith(ext, ignoreCase = true)) clean else "$clean$ext"
    }

    private fun readBoundedStream(input: java.io.InputStream?, maxBytes: Int): ByteArray {
        val stream = input ?: return ByteArray(0)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        stream.use {
            while (true) {
                val read = it.read(buf)
                if (read <= 0) break
                if (out.size() + read > maxBytes) error("响应体积超过限制（${maxBytes / 1024 / 1024} MB）")
                out.write(buf, 0, read)
            }
        }
        return out.toByteArray()
    }
}
