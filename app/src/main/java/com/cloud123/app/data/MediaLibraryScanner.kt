package com.cloud123.app.data

import com.cloud123.app.model.FilePage
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.coroutineContext
import kotlin.math.max

/**
 * 媒体库扫描：只扫媒体库根目录下一层（分类目录再下钻一层），
 * 文件夹按 TMDB 剧集匹配，散落视频按电影匹配；结果直接落 [MediaLibraryStore]。
 *
 * 与整理页共用同一套文件名解析与匹配口径，但不做重命名，只生成海报墙条目。
 */
class MediaLibraryScanner(
    private val files: CloudFileBackend,
    private val tmdb: TmdbApi,
) {
    data class Progress(val done: Int, val total: Int, val current: String)

    private data class Candidate(val file: PanFile, val categoryHint: String)

    private val categoryNames = setOf("电影", "剧集", "动漫", "综艺", "纪录片", "演唱会", "儿童", "其他")

    suspend fun scan(
        apiKey: String,
        rootId: String,
        rootName: String,
        existing: List<LibraryItem> = emptyList(),
        force: Boolean = false,
        onProgress: (Progress) -> Unit = {},
        onPartial: (List<LibraryItem>) -> Unit = {},
    ): List<LibraryItem> {
        val candidates = collectCandidates(rootId)
        if (candidates.isEmpty()) return emptyList()
        val oldByKey = existing.associateBy { it.key }
        // Keep result slots in source order while bounding coroutine count to the actual network
        // concurrency. A Semaphore around one async per file still allocates thousands of jobs.
        val results = arrayOfNulls<LibraryItem>(candidates.size)
        val nextIndex = AtomicInteger(0)
        val done = AtomicInteger(0)
        val failures = AtomicInteger(0)
        val partialLock = Mutex()
        var lastPartialDone = 0
        val workerCount = minOf(MAX_CONCURRENCY, candidates.size)
        coroutineScope {
            repeat(workerCount) {
                launch {
                    while (true) {
                        coroutineContext.ensureActive()
                        val index = nextIndex.getAndIncrement()
                        if (index >= candidates.size) break
                        val candidate = candidates[index]
                        val item = try {
                            resolveCandidate(apiKey, candidate, oldByKey[candidate.key()], force) ?: oldByKey[candidate.key()]
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            failures.incrementAndGet()
                            oldByKey[candidate.key()]
                        }
                        coroutineContext.ensureActive()
                        results[index] = item
                        val completed = done.incrementAndGet()
                        onProgress(Progress(completed, candidates.size, candidate.file.name))
                        if (completed % PARTIAL_BATCH == 0) {
                            partialLock.withLock {
                                val latest = done.get()
                                if (latest - lastPartialDone >= PARTIAL_BATCH) {
                                    onPartial(results.filterNotNull())
                                    lastPartialDone = latest
                                }
                            }
                        }
                    }
                }
            }
        }
        val finalResults = results.filterNotNull()
        onPartial(finalResults)
        check(failures.get() == 0) { "${failures.get()} 个条目读取失败；已保留原有媒体库，未把本次结果当成完整重扫，请稍后重试" }
        return finalResults
    }

    /** 文件详情「加入媒体库」：只匹配当前条目，不扫描整个目录。 */
    suspend fun resolveOne(apiKey: String, file: PanFile, existing: List<LibraryItem> = emptyList()): LibraryItem? {
        val key = (if (file.isFolder) "f:" else "m:") + file.id
        return resolveCandidate(apiKey, Candidate(file, ""), existing.firstOrNull { it.key == key }, force = true)
    }

    private fun Candidate.key(): String = (if (file.isFolder) "f:" else "m:") + file.id

    private suspend fun collectCandidates(rootId: String): List<Candidate> {
        val result = mutableListOf<Candidate>()
        val root = listAll(rootId, MAX_ITEMS)
        root.forEach { entry ->
            if (entry.name.startsWith(".") || entry.name in setOf("保险箱", "Transfer", "我的123备份")) return@forEach
            if (entry.isFolder && entry.name in categoryNames) {
                // 分类目录可能是几千部的大库，必须翻页收集，不能只看第一页。
                listAll(entry.id, MAX_ITEMS - result.size).forEach { child ->
                    if (child.name.startsWith(".")) return@forEach
                    if (child.isFolder || isVideoFile(child.name)) {
                        result += Candidate(child, entry.name)
                    }
                }
            } else if (entry.isFolder || isVideoFile(entry.name)) {
                result += Candidate(entry, "")
            }
        }
        require(result.size <= MAX_ITEMS && result.map { it.key() }.toSet().size == result.size) { "媒体库条目超过上限或包含重复目录" }
        return result
    }

    /** 列举不完整时停止，不以部分目录覆盖现有海报墙。 */
    private suspend fun listAll(parentId: String, limit: Int): List<PanFile> {
        require(limit > 0) { "媒体库条目已达上限，请缩小扫描范围" }
        return files.listAll(parentId, maxEntries = limit)
    }

    private suspend fun resolveCandidate(
        apiKey: String,
        candidate: Candidate,
        old: LibraryItem?,
        force: Boolean,
    ): LibraryItem? {
        val entry = candidate.file
        val now = System.currentTimeMillis()
        // 快速增量：目录名和身份都没变时直接沿用旧条目，不再列目录 / 请求 TMDB。
        // 需要发现新增集数时用全量重扫（force=true）走下面的完整解析。
        if (!force && old != null && old.tmdbId > 0 && old.folderName == entry.name && old.files.isNotEmpty()) {
            return old.copy(updatedAt = now)
        }
        var files = if (entry.isFolder) collectFolderFiles(entry.id, entry.name) else {
            listOf(entry.toLibraryFile(0, 0))
        }
        if (files.isEmpty()) return null
        if (old != null && old.tmdbId > 0 && old.folderName == entry.name) {
            val normalized = if (old.mediaType == "tv") assignEpisodes(files) else files
            return old.copy(files = normalized, updatedAt = now)
        }
        val existingId = parseTmdbId(entry.name)
        val looksTv = entry.isFolder && (
            candidate.categoryHint in setOf("剧集", "动漫", "综艺") ||
                looksLikeTv(entry.name) ||
                files.any { it.season > 0 || it.episode > 0 }
            )
        val mediaType = when {
            candidate.categoryHint == "电影" -> "movie"
            looksTv -> "tv"
            !entry.isFolder -> "movie"
            files.size > 1 && files.all { it.season == 0 && it.episode == 0 } -> "tv"
            else -> "movie"
        }
        if (mediaType == "tv") {
            files = assignEpisodes(files)
        }
        val (query, year) = parseMediaName(entry.name)
        val match = when {
            existingId > 0 -> null
            else -> matchTmdb(apiKey, query, year, mediaType)
        }
        val id = existingId.takeIf { it > 0 } ?: match?.id ?: return null
        val type = if (existingId > 0) mediaType else match?.mediaType ?: mediaType
        val detail = tmdb.details(apiKey, id, type)
        return LibraryItem(
            key = candidate.key(),
            tmdbId = id,
            mediaType = type,
            title = detail?.title?.takeIf { it.isNotBlank() } ?: match?.title ?: query,
            originalTitle = detail?.originalTitle?.takeIf { it.isNotBlank() } ?: match?.originalTitle.orEmpty(),
            year = detail?.year?.takeIf { it.isNotBlank() } ?: match?.year ?: year,
            posterPath = detail?.posterPath?.takeIf { it.isNotBlank() } ?: match?.posterPath.orEmpty(),
            backdropPath = detail?.backdropPath.orEmpty(),
            overview = detail?.overview.orEmpty(),
            rating = detail?.rating ?: 0.0,
            genres = detail?.genres.orEmpty(),
            runtimeMinutes = detail?.runtimeMinutes ?: 0,
            seasonCount = detail?.seasonCount ?: 0,
            collectionName = detail?.collectionName.orEmpty(),
            folderId = entry.id,
            folderName = entry.name,
            parentId = entry.parentId,
            isFolder = entry.isFolder,
            files = files,
            addedAt = old?.addedAt ?: now,
            updatedAt = now,
        )
    }

    private suspend fun collectFolderFiles(folderId: String, folderName: String): List<LibraryFile> {
        val nodes = mutableMapOf<String, PanFile>()
        val plan = FolderUploadPlanner.scan(FolderUploadPlanner.Node(folderId, folderName, true)) { id ->
            files.listAll(id).filterNot { it.name.startsWith(".") }.map { child ->
                nodes[child.id] = child
                FolderUploadPlanner.Node(child.id, child.name, child.isFolder)
            }
        }
        val output = plan.files.mapNotNull { (path, id) ->
            val child = nodes.getValue(id)
            if (!isVideoFile(child.name)) null else {
                val (season, episode) = parseEpisode(child.name, seasonHint(path.last()))
                child.toLibraryFile(season, episode)
            }
        }
        require(output.size <= MAX_FILES_PER_ITEM) { "单条媒体文件超过 $MAX_FILES_PER_ITEM 个，请缩小扫描范围" }
        require(output.map { it.id }.toSet().size == output.size) { "媒体目录中存在重复文件 ID" }
        return output
    }

    private fun PanFile.toLibraryFile(season: Int, episode: Int) = LibraryFile(
        id = id,
        name = name,
        etag = etag,
        parentId = parentId,
        size = size,
        season = season,
        episode = episode,
    )

    private fun assignEpisodes(files: List<LibraryFile>): List<LibraryFile> {
        val sorted = files.sortedWith(compareBy({ it.season }, { it.episode }, { it.name }))
        if (sorted.any { it.episode > 0 }) return sorted
        return sorted.mapIndexed { index, file -> file.copy(season = 1, episode = index + 1) }
    }

    private suspend fun matchTmdb(apiKey: String, query: String, year: String, mediaType: String): TmdbApi.Match? {
        if (apiKey.isBlank() || query.isBlank()) return null
        val types = if (mediaType == "tv") listOf("tv", "movie") else listOf("movie", "tv")
        var best: TmdbApi.Match? = null
        var bestScore = 0.0
        for (type in types) {
            val primary = tmdb.search(apiKey, query, year.takeIf { it.isNotBlank() }, type)
            val relaxed = if (primary.isEmpty() && year.isNotBlank()) {
                tmdb.search(apiKey, query, null, type)
            } else emptyList()
            (primary + relaxed).forEach { match ->
                val score = similarity(query, match.title, match.originalTitle, year, match.year)
                if (score > bestScore) {
                    bestScore = score
                    best = match
                }
            }
            if (bestScore >= 0.82) break
        }
        return best?.takeIf { bestScore >= 0.32 }
    }

    private fun seasonHint(folderName: String): Int =
        Regex("(?i)(?:s|season\\s*)(\\d{1,2})").find(folderName)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: Regex("第\\s*(\\d+)\\s*季").find(folderName)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: 1

    private fun parseEpisode(fileName: String, defaultSeason: Int): Pair<Int, Int> {
        Regex("(?i)s(\\d{1,2})[ ._-]*e(\\d{1,3})").find(fileName)?.let {
            return (it.groupValues[1].toIntOrNull() ?: defaultSeason) to (it.groupValues[2].toIntOrNull() ?: 0)
        }
        Regex("(?i)(\\d{1,2})x(\\d{1,3})").find(fileName)?.let {
            return it.groupValues[1].toInt() to it.groupValues[2].toInt()
        }
        Regex("第\\s*(\\d{1,3})\\s*[集话]").find(fileName)?.let {
            return defaultSeason to it.groupValues[1].toInt()
        }
        Regex("(?i)(?:^|[ ._-])e(?:p)?(\\d{1,3})(?:[ ._-]|$)").find(fileName)?.let {
            return defaultSeason to it.groupValues[1].toInt()
        }
        return defaultSeason to 0
    }

    private fun isVideoFile(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in
            setOf("mkv", "mp4", "avi", "mov", "wmv", "flv", "ts", "m2ts", "m4v", "webm", "rmvb")

    private fun parseTmdbId(raw: String): Int =
        Regex("\\{tmdb(?:id)?[-=]?(\\d+)\\}", RegexOption.IGNORE_CASE)
            .find(raw)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    private fun looksLikeTv(name: String): Boolean =
        Regex("(?i)(s\\d{1,2}\\s*e\\d{1,2}|s\\d{1,2}(?:[ ._-]|$)|season\\s*\\d|第\\s*\\d+\\s*季)")
            .containsMatchIn(name)

    private fun parseMediaName(raw: String): Pair<String, String> {
        var name = raw.substringBeforeLast('.', raw)
        name = name.replace(Regex("\\{tmdb(?:id)?[-=]?\\d+\\}", RegexOption.IGNORE_CASE), " ")
        name = name.replace(Regex("[\\[【(（]((?:19|20)\\d{2})[\\]】)）]"), " $1 ")
        name = name.replace(Regex("[\\[【(（].*?[\\]】)）]"), " ")
        name = name.replace('.', ' ').replace('_', ' ')
        val yearMatch = Regex("(?<!\\d)((?:19|20)\\d{2})(?!\\d)").find(name)
        val year = yearMatch?.groupValues?.get(1).orEmpty()
        var title = if (yearMatch != null) name.substring(0, yearMatch.range.first) else name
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
        return (title.ifBlank { raw }) to year
    }

    private fun similarity(query: String, title: String, original: String, queryYear: String, resultYear: String): Double {
        val q = normalize(query)
        if (q.isEmpty()) return 0.0
        var best = 0.0
        listOf(title, original).map(::normalize).filter { it.isNotEmpty() }.forEach { candidate ->
            val base = when {
                candidate == q -> 1.0
                candidate.contains(q) || q.contains(candidate) -> 0.86
                else -> bigramJaccard(q, candidate)
            }
            val penalty = if (queryYear.isBlank() || resultYear.isBlank() || queryYear == resultYear) 0.0 else 0.18
            best = max(best, (base - penalty).coerceIn(0.0, 1.0))
        }
        return best
    }

    private fun normalize(text: String): String =
        text.lowercase().replace(Regex("[\\s\\p{Punct}，。！？、：；「」『』（）《》【】·]"), "")

    private fun bigramJaccard(a: String, b: String): Double {
        if (a.length < 2 || b.length < 2) return if (a == b) 1.0 else 0.0
        val left = (0 until a.length - 1).map { a.substring(it, it + 2) }.toSet()
        val right = (0 until b.length - 1).map { b.substring(it, it + 2) }.toSet()
        if (left.isEmpty() || right.isEmpty()) return 0.0
        return left.intersect(right).size.toDouble() / left.union(right).size
    }

    private companion object {
        const val MAX_ITEMS = 5000
        const val MAX_FILES_PER_ITEM = 3000
        private const val MAX_CONCURRENCY = 6
        private const val PARTIAL_BATCH = 20
    }
}
