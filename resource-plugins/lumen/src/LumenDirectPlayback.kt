package com.cloud123.app.data

import android.content.Context
import com.cloud123.app.AppGraph
import com.cloud123.app.core.AccountStorageKeys
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

internal data class LumenDirectSelection(
    val item: LumenItem,
    val ref: SharedLinkRef,
    val shareUrl: String,
    val videos: List<LibraryFile>,
    val originals: List<SharedLinkFile>,
)

/**
 * 光影阁免转存按选集直播放映：
 * - 通过 123 分享目录扫描提取可播放视频并按季/集排序；
 * - 仅缓存脱敏后的选集展示清单（不落盘分享引用、临时直链或 ETag）；
 * - 播放时直接通过 [SharedLinkApi.video] 解析分享 v2 原文件节点或在线播放流，不写入云盘、不写个人播放记录。
 */
internal object LumenDirectPlayback {
    private val json = Json { ignoreUnknownKeys = true }
    private val seasonPattern = Regex("""(?i)(?:season[ ._-]*|s)(\d{1,2})(?=\b|_|e\d)|第\s*(\d{1,2})\s*季""")
    private val episodePattern = Regex("""(?i)(?<![a-z])e(?:p|pisode)?[ ._-]*(\d{1,4})(?!\d)|第\s*(\d{1,4})\s*[集话]""")
    private val bracketEpisode = Regex("""\[(\d{1,3})]""")
    private val numberedEpisode = Regex("""(?:^|[ ._-])(\d{1,3})$""")

    private fun episodeCacheFile(context: Context, itemId: String): File {
        val dir = File(context.cacheDir, "lumen_episodes")
        return File(dir, "${AccountStorageKeys.sessionFingerprint(itemId)}.json")
    }

    suspend fun loadCachedEpisodes(context: Context, itemId: String): List<LibraryFile> = withContext(Dispatchers.IO) {
        val file = episodeCacheFile(context, itemId)
        if (!file.isFile || file.length() !in 1..(2L * 1024 * 1024)) return@withContext emptyList()
        runCatching {
            val rows = json.decodeFromString<List<LibraryFile>>(file.readText(Charsets.UTF_8))
            val seen = hashSetOf<String>()
            rows.filter { it.id.isNotBlank() && seen.add(it.id) }
        }.getOrDefault(emptyList())
    }

    suspend fun saveCachedEpisodes(context: Context, itemId: String, videos: List<LibraryFile>) = withContext(Dispatchers.IO) {
        runCatching {
            val file = episodeCacheFile(context, itemId)
            file.parentFile?.mkdirs()
            val sanitized = videos.map { it.copy(etag = "", parentId = "") }
            file.writeText(json.encodeToString(sanitized), Charsets.UTF_8)
        }
    }

    internal fun episodeNumbers(name: String, path: List<String>): Pair<Int, Int> {
        val stem = name.substringBeforeLast('.')
        val season = (path + stem).asReversed().firstNotNullOfOrNull {
            seasonPattern.find(it)?.groupValues?.drop(1)?.firstNotNullOfOrNull { n -> n.toIntOrNull() }
        } ?: 1
        val episode = (episodePattern.find(stem) ?: bracketEpisode.find(stem) ?: numberedEpisode.find(stem))
            ?.groupValues?.drop(1)?.firstNotNullOfOrNull { it.toIntOrNull() } ?: 0
        return season to episode
    }

    suspend fun resolveSelection(
        context: Context,
        item: LumenItem,
        existingRef: SharedLinkRef? = null,
        existingShareUrl: String = "",
    ): LumenDirectSelection {
        if (AppGraph.cloud123Auth.currentTokenOrNull() == null) {
            throw IllegalStateException("请先登录 123 云盘后再直接播放")
        }
        val (ref, shareUrl) = if (existingRef != null) {
            existingRef to existingShareUrl
        } else {
            val transfer = LumenApi.requestTransfer(item.id)
            val parsed = transfer.shareRef
                ?: throw IllegalStateException("未解析到有效的 123 分享链接")
            parsed to transfer.url
        }
        val videos = scanShareVideos(item, ref)
        val selection = LumenDirectSelection(
            item = item,
            ref = ref,
            shareUrl = shareUrl,
            videos = videos.first,
            originals = videos.second,
        )
        saveCachedEpisodes(context, item.id, selection.videos)
        return selection
    }

    private suspend fun scanShareVideos(
        item: LumenItem,
        ref: SharedLinkRef,
    ): Pair<List<LibraryFile>, List<SharedLinkFile>> = withContext(Dispatchers.IO) {
        val queue = ArrayDeque<Pair<Long, List<String>>>()
        queue.add(0L to emptyList())
        val visited = hashSetOf(0L)
        val rows = linkedMapOf<String, Pair<SharedLinkFile, List<String>>>()
        var foldersScanned = 0
        while (queue.isNotEmpty()) {
            currentCoroutineContext().ensureActive()
            val (parentId, path) = queue.removeFirst()
            if (path.size > 16) continue
            foldersScanned++
            if (foldersScanned > 60) break
            val children = AppGraph.cloud123SharedLinks.listAll(ref, parentId)
            for (child in children) {
                if (child.isFolder) {
                    val folderId = child.id.toLongOrNull() ?: continue
                    if (folderId > 0 && visited.add(folderId)) {
                        queue.addLast(folderId to (path + child.name))
                    }
                } else if (fileCategoryOf(child.name) == FileCategory.VIDEO) {
                    rows[child.id] = child to path
                    if (rows.size >= 2000) break
                }
            }
            if (rows.size >= 2000) break
        }
        val isSeries = item.mediaType.equals("tv", ignoreCase = true) || rows.size > 1
        val libraryFiles = rows.values.map { (file, path) ->
            val (season, episode) = if (isSeries) episodeNumbers(file.name, path) else 0 to 0
            LibraryFile(
                id = file.id,
                name = file.name,
                etag = "",
                parentId = "",
                size = file.size,
                season = season,
                episode = episode,
            )
        }.sortedWith(
            compareBy<LibraryFile>({ it.season }, { it.episode }).thenComparator { a, b ->
                MediaSourceRepository.compareEpisodeNames(a.name, b.name)
            },
        )
        if (libraryFiles.isEmpty()) {
            throw IllegalStateException("该资源中没有可播放的视频")
        }
        val orderedOriginals = libraryFiles.map { rows.getValue(it.id).first }
        libraryFiles to orderedOriginals
    }

    fun buildPlaylist(
        selection: LumenDirectSelection,
        chosen: LibraryFile? = null,
    ): SharedPlaybackPlaylist {
        val chosenIndex = chosen?.let { target ->
            selection.videos.indexOfFirst { it.id == target.id }
        }?.takeIf { it >= 0 } ?: 0
        val panEpisodes = selection.videos.map { file ->
            PanFile(
                id = file.id,
                name = file.name,
                isFolder = false,
                size = file.size,
                downloadSize = file.size,
                modifiedAt = 0L,
                createdAt = 0L,
                isSystem = false,
                parentId = "",
                etag = "",
                s3KeyFlag = "",
                downloadUrl = "",
                thumbnail = "",
                directLink = 0,
                liveSize = 0L,
                liveLink = "",
            )
        }
        val byId = selection.originals.associateBy { it.id }
        return SharedPlaybackPlaylist(
            title = selection.item.displayTitle,
            episodes = panEpisodes,
            initialIndex = chosenIndex,
            resolveEpisode = { episode, refresh ->
                val original = byId[episode.id] ?: throw SharedVideoError("未找到该选集对应的分享文件")
                AppGraph.cloud123SharedLinks.video(selection.ref, original, refresh)
            },
        )
    }

    fun friendlyEpisodeLabel(file: LibraryFile, index: Int): String {
        val ep = when {
            file.season > 0 && file.episode > 0 -> "S%02dE%02d".format(file.season, file.episode)
            file.episode > 0 -> "第${file.episode}集"
            else -> MediaSourceRepository.episodeDisplayName(file.name).ifBlank { "第${index + 1}集" }
        }
        return ep
    }
}
