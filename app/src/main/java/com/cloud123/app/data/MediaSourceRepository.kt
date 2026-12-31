package com.cloud123.app.data

import com.cloud123.app.AppGraph
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AppConfig
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.model.PanFile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.Locale

/** 播放用媒体源：原画直链 + 备用候选直链/转码流 + 同目录字幕候选 + 同目录剧集。 */
data class MediaSource(
    val url: String,
    val subtitles: List<PanFile>,
    val episodes: List<PanFile>,
    val episodeIndex: Int,
    val fallbackUrls: List<String> = emptyList(),
    val mimeType: String? = null,
    val requestHeaders: Map<String, String> = emptyMap(),
) {
    fun allUrls(): List<String> = (listOf(url) + fallbackUrls).filter { it.isNotBlank() }.distinct()
    override fun toString(): String = "MediaSource(episodeIndex=$episodeIndex, mimeType=$mimeType)"
}

/** 分享直链免转存播放列表（供独立光影阁插件或 123 分享播放复用，不写云盘也不写个人播放记录）。 */
class SharedPlaybackPlaylist(
    val title: String,
    val episodes: List<PanFile>,
    val initialIndex: Int,
    private val resolveEpisode: suspend (episode: PanFile, refresh: Boolean) -> SharedVideo,
) {
    val initial: PanFile get() = episodes[initialIndex.coerceIn(0, (episodes.size - 1).coerceAtLeast(0))]

    suspend fun resolve(file: PanFile, refresh: Boolean): MediaSource {
        val index = episodes.indexOfFirst { it.id == file.id }.takeIf { it >= 0 } ?: 0
        val target = episodes.getOrNull(index) ?: file
        val video = resolveEpisode(target, refresh)
        return MediaSource(
            url = video.url,
            subtitles = emptyList(),
            episodes = episodes,
            episodeIndex = index,
            mimeType = video.mimeType,
            requestHeaders = video.headers,
        )
    }
}

/** 单次播放尝试：地址与可选百度 UA 覆盖策略。 */
data class PlaybackAttempt(
    val url: String,
    val baiduUserAgentOverride: String? = null,
)

/** 视频播放源通过现有列表直链或 v2 download_info 获取（默认安卓口径，备份开关开时走网页 detail profile）；字幕与剧集来自同目录文件列表。 */
object MediaSourceRepository {

    suspend fun resolve(
        source: PanFile,
        parentId: String,
        provider: CloudProvider = AppGraph.provider.current,
        entries: List<PanFile>? = null,
    ): MediaSource {
        val siblings = entries ?: listAllEntries(parentId.ifEmpty { source.parentId }, provider)
        val urls = linkedSetOf<String>()
        val listed = siblings.firstOrNull { it.id == source.id }
        if (listed != null && isDirectMediaUrl(listed.downloadUrl)) {
            urls += listed.downloadUrl
        }
        if (isDirectMediaUrl(source.downloadUrl)) {
            urls += source.downloadUrl
        }
        val needQuarkHlsCandidate = provider == com.cloud123.app.core.CloudProvider.QUARK &&
            fileCategoryOf(source.name) == FileCategory.VIDEO &&
            source.size > 90L * 1024 * 1024
        if (urls.isEmpty() || provider == com.cloud123.app.core.CloudProvider.BAIDU || needQuarkHlsCandidate) {
            // 历史项没有临时签名和 s3KeyFlag；百度还需拉取多节点与云端转码流兜底，夸克大视频补充 HLS 转码流兜底。
            val current = listed
                ?: try {
                    AppGraph.filesFor(provider).info(source.id)?.takeIf { it.id == source.id && !it.trashed && !it.isFolder }
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    if (urls.isEmpty()) throw error else null
                }
                ?: source.takeIf { it.etag.isNotBlank() && it.s3KeyFlag.isNotBlank() }
                ?: if (urls.isNotEmpty()) source else throw ApiException("找不到原文件，请检查文件是否已删除")
            current.downloadUrl.takeIf(::isDirectMediaUrl)?.let(urls::add)
            var directError: Exception? = null
            if (urls.isEmpty() || provider == com.cloud123.app.core.CloudProvider.BAIDU) {
                try {
                    urls += downloadCandidates(current, provider)
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    directError = error
                    val allowQuarkHlsFallback = provider == com.cloud123.app.core.CloudProvider.QUARK &&
                        error !is com.cloud123.app.core.AuthExpiredException &&
                        fileCategoryOf(current.name) == FileCategory.VIDEO
                    if (urls.isEmpty() && provider != com.cloud123.app.core.CloudProvider.BAIDU && !allowQuarkHlsFallback) {
                        throw error
                    }
                }
            }
            if (provider == com.cloud123.app.core.CloudProvider.BAIDU) {
                urls += AppGraph.baiduFiles.videoStreamingFallbackUrls(current)
            } else if (provider == com.cloud123.app.core.CloudProvider.QUARK &&
                (urls.isEmpty() || (fileCategoryOf(current.name) == FileCategory.VIDEO && current.size > 90L * 1024 * 1024))
            ) {
                try {
                    urls += AppGraph.quarkFiles.videoStreamingFallbackUrls(current)
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    if (urls.isEmpty()) throw if (error is com.cloud123.app.core.AuthExpiredException) error else (error.takeIf { it is ApiException } ?: directError ?: error)
                }
            }
            if (urls.isEmpty() && directError != null) throw directError
        }
        if (urls.isEmpty()) throw ApiException("找不到原文件，请检查文件是否已删除")
        val ordered = urls.toList()
        val episodes = collectEpisodes(siblings)
        return MediaSource(
            url = ordered.first(),
            subtitles = discoverSubtitles(source, siblings),
            episodes = episodes,
            episodeIndex = episodes.indexOfFirst { it.id == source.id },
            fallbackUrls = ordered.drop(1),
        )
    }

    /** 判定播放地址是否为 HLS（`.m3u8` 或百度 `/api/streaming`）。 */
    fun isHlsUrl(url: String): Boolean =
        url.contains("/api/streaming", ignoreCase = true) ||
            url.substringBefore('?').substringBefore('#').endsWith(".m3u8", ignoreCase = true)

    /** 构造按可靠性排序的播放重试序列；百度 dlink 优先浏览器 UA → NetdiskUA → pan.baidu.com，限制直链重试数避免反复重建播放器，最后切云端 M3U8 转码流。 */
    internal fun buildPlaybackAttempts(
        urls: List<String>,
        provider: com.cloud123.app.core.CloudProvider,
    ): List<PlaybackAttempt> {
        val clean = urls.map(String::trim).filter(String::isNotBlank).distinct()
        if (clean.isEmpty()) return emptyList()
        if (provider != com.cloud123.app.core.CloudProvider.BAIDU) {
            return clean.map { PlaybackAttempt(it) }
        }
        val direct = clean.filterNot(::isHlsUrl)
        val hls = clean.filter(::isHlsUrl)
        val result = linkedSetOf<PlaybackAttempt>()

        // 对 d.pcs.baidu.com 的 dlink 优先用 pan.baidu.com UA（真机实测 23GB 视频直连通过，避免 31326），再试 NetdiskUA 与浏览器 UA
        val dlinks = direct.filter { it.contains("d.pcs.baidu.com", ignoreCase = true) }
        val otherDirect = direct.filterNot { it.contains("d.pcs.baidu.com", ignoreCase = true) }

        dlinks.firstOrNull()?.let { dlink ->
            result += PlaybackAttempt(dlink, baiduUserAgentOverride = com.cloud123.app.core.BaiduConfig.PAN_USER_AGENT)
            result += PlaybackAttempt(dlink, baiduUserAgentOverride = null)
            result += PlaybackAttempt(dlink, baiduUserAgentOverride = com.cloud123.app.core.BaiduConfig.USER_AGENT)
        }
        // 其他 CDN 节点按 host+path 去重且最多取 2 个，避免 9 次重复失败拖慢并压垮播放器
        val seenOther = HashSet<String>()
        for (url in otherDirect) {
            val hostPath = runCatching {
                val u = java.net.URI(url)
                "${u.host?.lowercase()}${u.path}"
            }.getOrDefault(url)
            if (seenOther.add(hostPath)) {
                result += PlaybackAttempt(url, baiduUserAgentOverride = null)
                if (seenOther.size >= 2) break
            }
        }
        if (dlinks.isEmpty()) {
            otherDirect.firstOrNull()?.let { first ->
                result += PlaybackAttempt(first, baiduUserAgentOverride = com.cloud123.app.core.BaiduConfig.PAN_USER_AGENT)
                result += PlaybackAttempt(first, baiduUserAgentOverride = com.cloud123.app.core.BaiduConfig.USER_AGENT)
            }
        }
        hls.forEach { result += PlaybackAttempt(it, baiduUserAgentOverride = null) }
        return result.toList()
    }

    /** 网络 / HTTP / 清单或容器解析异常允许自动切换下一条播放候选。 */
    internal fun isRetryablePlaybackErrorCode(errorCode: Int): Boolean =
        errorCode in RETRYABLE_PLAYBACK_ERROR_CODES

    private val RETRYABLE_PLAYBACK_ERROR_CODES = setOf(
        2000, // ERROR_CODE_IO_UNSPECIFIED
        2001, // ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
        2002, // ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
        2003, // ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE
        2004, // ERROR_CODE_IO_BAD_HTTP_STATUS
        2005, // ERROR_CODE_IO_FILE_NOT_FOUND
        2007, // ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED
        2008, // ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE
        3001, // ERROR_CODE_PARSING_CONTAINER_MALFORMED
        3002, // ERROR_CODE_PARSING_MANIFEST_MALFORMED
        3003, // ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
        3004, // ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED
    )

    /** 按 fileId 获取原片直链。 */
    suspend fun downloadInfo(file: PanFile, provider: CloudProvider = AppGraph.provider.current): String =
        downloadCandidates(file, provider).first()

    /**
     * 扫库缓存不保存临时直链，缓存里的 etag/s3KeyFlag 也可能缺失或过期。
     * 解析失败时按 fileId 重新取元数据再换直链，不要求用户重新扫库。
     * forceRefresh 用于播放 IO 失败后绕过可能已失效的列表直链。
     */
    suspend fun freshDownloadUrl(
        file: PanFile,
        forceRefresh: Boolean = false,
        provider: CloudProvider = AppGraph.provider.current,
    ): String = playbackUrls(file, forceRefresh, provider).first()

    /**
     * 播放候选直链，按可靠性排序：列表/详情的 https 直链在前（扫库后能播的就是它），
     * download_info 调度节点在后。真机出现过缓存曲目只有调度节点时播放失败、重新扫库
     * 拿到列表直链才恢复，所以不能只靠 download_info 一个地址。
     */
    suspend fun playbackUrls(
        file: PanFile,
        forceRefresh: Boolean = false,
        provider: CloudProvider = AppGraph.provider.current,
    ): List<String> {
        val urls = linkedSetOf<String>()
        if (!forceRefresh) file.downloadUrl.takeIf(::isDirectMediaUrl)?.let(urls::add)
        var failure: Exception? = null
        var current: PanFile? = null
        if (urls.isEmpty() || forceRefresh) {
            current = try {
                AppGraph.filesFor(provider).info(file.id)?.takeIf { it.id == file.id && !it.trashed && !it.isFolder }
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) { failure = error; null }
            current?.downloadUrl?.takeIf(::isDirectMediaUrl)?.let(urls::add)
        }
        if (urls.isEmpty() && file.parentId.isNotBlank()) {
            // 详情不带直链时列同目录取列表直链，和重新扫库拿到的是同一种地址。
            try {
                listAllEntries(file.parentId, provider).firstOrNull { it.id == file.id }
                    ?.downloadUrl?.takeIf(::isDirectMediaUrl)?.let(urls::add)
            } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) { failure = failure ?: error }
        }
        val meta = current ?: file
        if (provider != com.cloud123.app.core.CloudProvider.CLOUD123 ||
            (meta.etag.isNotBlank() && meta.s3KeyFlag.isNotBlank())
        ) {
            try { urls += downloadCandidates(meta, provider) }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) { failure = failure ?: error }
        }
        if (provider == com.cloud123.app.core.CloudProvider.BAIDU) {
            urls += AppGraph.baiduFiles.videoStreamingFallbackUrls(meta)
        } else if (provider == com.cloud123.app.core.CloudProvider.QUARK &&
            (urls.isEmpty() || (fileCategoryOf(meta.name) == FileCategory.VIDEO && meta.size > 90L * 1024 * 1024))
        ) {
            try { urls += AppGraph.quarkFiles.videoStreamingFallbackUrls(meta) }
            catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
            catch (error: Exception) {
                if (error is com.cloud123.app.core.AuthExpiredException) failure = error
                else failure = failure ?: error
            }
        }
        if (urls.isEmpty()) throw failure ?: ApiException("找不到原文件，请检查文件是否已删除")
        return urls.toList()
    }

    internal fun newPlaybackCandidates(existing: List<String>, refreshed: List<String>): List<String> {
        val tried = existing.toHashSet()
        return refreshed.filter { tried.add(it) }
    }

    /** 保留所有合法调度节点供下载失败时切换；不把缩略图当原文件。 */
    suspend fun downloadCandidates(file: PanFile, provider: CloudProvider = AppGraph.provider.current): List<String> {
        return when (provider) {
            com.cloud123.app.core.CloudProvider.GUANGYA,
            com.cloud123.app.core.CloudProvider.PAN115,
            com.cloud123.app.core.CloudProvider.BAIDU,
            com.cloud123.app.core.CloudProvider.PIKPAK,
            com.cloud123.app.core.CloudProvider.QUARK -> AppGraph.filesFor(provider).directDownloadUrls(file)
            com.cloud123.app.core.CloudProvider.CLOUD123 -> downloadCandidates123(file)
        }
    }

    suspend fun downloadCandidates123(file: PanFile): List<String> {
        if (file.etag.isEmpty() || file.s3KeyFlag.isEmpty()) {
            throw ApiException("缺少直链定位信息")
        }
        val body = buildJsonObject {
            put("driveId", 0)
            put("etag", file.etag)
            put("fileId", file.id)
            put("s3keyFlag", file.s3KeyFlag)
            put("FileName", file.name)
            put("Size", file.size.toString())
        }
        val data = (if (AppConfig.USE_WEB_API_BACKUP) AppGraph.webDetail else AppGraph.api).post("/v2/file/download_info", body)
            ?: throw ApiException("下载信息未返回数据")
        val path = data.stringOfKeys("downloadPath", "DownloadPath")
        if (path.isEmpty()) throw ApiException("下载信息未返回直链")
        if (isDirectMediaUrl(path)) {
            return if (path.startsWith("http://")) {
                listOf("https://" + path.removePrefix("http://"), path)
            } else listOf(path)
        }
        val list = (data["dispatchList"] ?: data["DispatchList"]) as? JsonArray ?: JsonArray(emptyList())
        val urls = list.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val prefix = item.stringOfKeys("prefix", "Prefix").trimEnd('/')
            if (prefix.isEmpty()) null else "$prefix/${path.trimStart('/')}".takeIf(::isDirectMediaUrl)
        }.distinct().take(16)
        if (urls.isEmpty()) throw ApiException("下载信息未返回节点")
        // 明文 http 节点会被系统网络策略拦截（播放器直接 IO 失败），https 优先，
        // 只有 http 时先试同主机 https 再回退原地址。
        val https = urls.filter { it.startsWith("https://") }
        val upgraded = urls.filter { it.startsWith("http://") }
            .map { "https://" + it.removePrefix("http://") }
        return (https + upgraded + urls).distinct()
    }

    /** 同目录列举：失败不阻断起播（字幕与选集都是增强能力）。 */
    private suspend fun listAllEntries(parentId: String, provider: CloudProvider): List<PanFile> {
        if (parentId.isEmpty()) return emptyList()
        return try { AppGraph.filesFor(provider).listAll(parentId) }
        catch (error: kotlinx.coroutines.CancellationException) { throw error }
        catch (_: Exception) { emptyList() }
    }

    /** 同目录字幕发现：按主名匹配打分后只留正分条目，降序。 */
    fun discoverSubtitles(target: PanFile, entries: List<PanFile>): List<PanFile> {
        return entries.filter { entry ->
            !entry.isFolder && fileCategoryOf(entry.name) == FileCategory.SUBTITLE &&
                subtitleMatchScore(target.name, entry.name) > 0
        }.sortedByDescending { subtitleMatchScore(target.name, it.name) }
    }

    /** 剧集列表：同目录视频按文件名自然排序（E2 在 E10 前）。 */
    fun collectEpisodes(entries: List<PanFile>): List<PanFile> {
        return entries.filter { !it.isFolder && fileCategoryOf(it.name) == FileCategory.VIDEO }
            .sortedWith { left, right -> compareEpisodeNames(left.name, right.name) }
    }

    /** 直链地址判定：缩略图地址（_24_24 / trade_key）不能当媒体源。 */
    fun isDirectMediaUrl(url: String): Boolean {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return false
        val noHash = url.substringBefore('#')
        if (Regex("([?&])trade_key=", RegexOption.IGNORE_CASE).containsMatchIn(noHash)) return false
        val path = url.split(Regex("[?#]")).firstOrNull().orEmpty()
        return !Regex("_\\d+_\\d+$").containsMatchIn(path)
    }

    /** 字幕与视频的匹配打分：同主名 100；前缀包含 80/60，中文标记 +5。 */
    fun subtitleMatchScore(videoName: String, subtitleName: String): Int {
        val videoBase = baseName(videoName).lowercase(Locale.ROOT)
        val subtitleBase = baseName(subtitleName).lowercase(Locale.ROOT)
        if (videoBase.isEmpty() || subtitleBase.isEmpty()) return 0
        if (subtitleBase == videoBase) return 100
        if (subtitleBase.startsWith(videoBase)) return 80 + chineseBonus(subtitleBase)
        if (videoBase.startsWith(subtitleBase) && subtitleBase.length >= minOf(8, videoBase.length)) {
            return 60 + chineseBonus(subtitleBase)
        }
        return 0
    }

    private fun chineseBonus(base: String): Int =
        if (Regex("(ch|chs|cht|zh|sc|tc|简|繁|中字)").containsMatchIn(base)) 5 else 0

    private fun baseName(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) fileName.substring(0, dot) else fileName
    }

    /** 集号识别：S01E05 / 第 05 集 / [05] / EP05。 */
    fun episodeNumberFromName(fileName: String): Int {
        val markers = listOf(
            Regex("(?:^|[^a-z0-9])(?:s\\d{1,2})?e(\\d{1,3})(?:[^0-9]|$)", RegexOption.IGNORE_CASE),
            Regex("第\\s*(\\d{1,3})\\s*[集话話回]"),
            Regex("\\[(\\d{1,3})\\]"),
            Regex("(?:^|[^0-9])ep\\s*(\\d{1,3})(?:[^0-9]|$)", RegexOption.IGNORE_CASE),
        )
        for (marker in markers) {
            val match = marker.find(fileName) ?: continue
            val value = match.groupValues.getOrNull(1)?.toIntOrNull() ?: 0
            if (value > 0) return value
        }
        return 0
    }

    fun episodeLabel(fileName: String, index: Int): String {
        val number = episodeNumberFromName(fileName)
        return "第 ${if (number > 0) number else index + 1} 集"
    }

    fun episodeDisplayName(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0) fileName.substring(0, dot) else fileName
    }

    /** 数字感知的自然比较：E2 排在 E10 前面。 */
    fun compareEpisodeNames(a: String, b: String): Int {
        val left = a.lowercase(Locale.ROOT)
        val right = b.lowercase(Locale.ROOT)
        var i = 0
        var j = 0
        while (i < left.length && j < right.length) {
            val leftDigit = left[i].isDigit()
            val rightDigit = right[j].isDigit()
            if (leftDigit && rightDigit) {
                var endLeft = i
                while (endLeft < left.length && left[endLeft].isDigit()) endLeft += 1
                var endRight = j
                while (endRight < right.length && right[endRight].isDigit()) endRight += 1
                val numberLeft = left.substring(i, endLeft).toLongOrNull() ?: 0
                val numberRight = right.substring(j, endRight).toLongOrNull() ?: 0
                if (numberLeft != numberRight) return numberLeft.compareTo(numberRight)
                i = endLeft
                j = endRight
                continue
            }
            if (left[i] != right[j]) return left[i].compareTo(right[j])
            i += 1
            j += 1
        }
        return (left.length - i).compareTo(right.length - j)
    }
}

private fun JsonObject.stringOfKeys(vararg keys: String): String {
    for (key in keys) {
        val value = this[key]?.jsonPrimitive?.contentOrNull
        if (!value.isNullOrEmpty()) return value
    }
    return ""
}
