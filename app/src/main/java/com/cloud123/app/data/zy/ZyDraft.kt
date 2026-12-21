package com.cloud123.app.data.zy

import com.cloud123.app.AppGraph
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.data.MediaMeta
import com.cloud123.app.data.MediaMetaRepository
import com.cloud123.app.data.ShareApi
import com.cloud123.app.data.parseSharedLinkForProvider
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey
import kotlinx.coroutines.*
import org.json.JSONObject
import java.util.Locale

internal data class ZyDraft(
    val size: String = "", val points: String = "2", val status: String = "连载中",
    val resolutions: Set<String> = emptySet(), val channels: Set<String> = emptySet(),
    val languages: Set<String> = emptySet(), val types: Set<String> = emptySet(),
    val note: String = "", val kind: String = "", val warning: String = "",
    val audioCodec: String = "", val audioChannels: Int = 0, val videoCodec: String = "", val videoProfile: String = "",
    val sampleName: String = "",
) {
    companion object {
        val resolutionOptions = listOf("480P", "720P", "1080P", "2K", "4K", "4K HDR", "4K DoVi", "8K")
        val channelOptions = listOf("蓝光原盘/ISO", "蓝光原盘/REMUX", "BDRip/BluRayEncode", "HDTV/HDTVRip", "WEB-DL/WEBRip")
        val languageOptions = listOf("生肉", "简中", "繁中", "简英双语", "繁英双语", "简日双语", "简韩双语", "繁韩双语")
        val typeOptions = listOf("内嵌", "外挂", "内封")
        val statuses = listOf("连载中", "已完结", "疑似失效")
        private val tmdbPattern = Regex("""(?i)(?:^|[^a-z])tmdb(?:id)?[\s=:_-]*(\d{1,10})(?!\d)""")
        private val episodes = Regex("""(?i)\bS\d{1,3}(?:E\d+)?\b|\bseason[ ._-]*\d+|第.{1,5}[季集]|剧集|电视剧""")
        fun tmdb(name: String): String = tmdbPattern.find(name)?.groupValues?.get(1)
            ?.toLongOrNull()?.takeIf { it > 0 }?.toString().orEmpty()

        fun seed(name: String, meta: MediaMeta?): ZyDraft {
            val raw = name.uppercase(Locale.ROOT)
            val width = meta?.width ?: 0
            val height = meta?.height ?: 0
            val resolution = when {
                width >= 7000 || height >= 4000 || "8K" in raw -> "8K"
                width >= 3500 || height >= 2000 || "2160" in raw || "4K" in raw -> when {
                    "DOLBY VISION" in raw || "DOVI" in raw || Regex("""\bDV\b""").containsMatchIn(raw) || meta?.hdr?.contains("Dolby", true) == true -> "4K DoVi"
                    "HDR" in raw || !meta?.hdr.isNullOrBlank() -> "4K HDR"
                    else -> "4K"
                }
                width >= 2400 || height >= 1400 || "2K" in raw -> "2K"
                width >= 1800 || height >= 1000 || "1080" in raw -> "1080P"
                width >= 1200 || height >= 700 || "720P" in raw -> "720P"
                height > 0 || "480P" in raw -> "480P"
                else -> ""
            }
            val channel = when {
                "REMUX" in raw -> channelOptions[1]
                "原盘" in raw || ".ISO" in raw -> channelOptions[0]
                "BLURAY" in raw || "BLU-RAY" in raw || "BDRIP" in raw -> channelOptions[2]
                "HDTV" in raw -> channelOptions[3]
                "WEB" in raw -> channelOptions[4]
                else -> ""
            }
            val subs = meta?.tracks.orEmpty().filter { it.subtitle }
            val labels = subs.joinToString(" ") { it.language + it.title } + raw
            val languages = languageOptions.filterTo(mutableSetOf()) { it in labels }
            if ("简体" in labels || "CHS" in labels || "ZHS" in labels) languages += "简中"
            if ("繁体" in labels || "CHT" in labels || "ZHT" in labels) languages += "繁中"
            val types = typeOptions.filterTo(mutableSetOf()) { it in raw }
            if (subs.isNotEmpty()) types += "内封"
            val info = buildList {
                if (width > 0 && height > 0) add("$width × $height")
                if (meta != null) {
                    add(meta.videoCodec); add(meta.hdr)
                    addAll(meta.tracks.map { (if (it.subtitle) "字幕" else "音轨") + " ${it.language} ${it.description}" }.distinct())
                }
            }.filter { it.isNotBlank() }.joinToString("\n")
            val kind = when {
                episodes.containsMatchIn(name) -> "tv"
                "电影" in raw || "MOVIE" in raw -> "movie"
                else -> ""
            }
            return ZyDraft(resolutions = setOf(resolution).filterTo(mutableSetOf()) { it.isNotBlank() },
                channels = setOf(channel).filterTo(mutableSetOf()) { it.isNotBlank() }, languages = languages,
                types = types, note = info, kind = kind, audioCodec = meta?.audioCodec.orEmpty(),
                audioChannels = meta?.channels ?: 0, videoCodec = meta?.videoCodec.orEmpty(), videoProfile = meta?.hdr.orEmpty())
        }

        suspend fun prepare(file: PanFile, prefs: ZyPreferences): ZyDraft = withContext(Dispatchers.IO) {
            require(file.isFolder && !file.trashed && file.trashedAt == 0L && !file.isSystem) { "只支持投稿普通文件夹" }
            val token = AppGraph.auth.requireToken()
            val size = file.folderSize?.takeIf { it > 0 } ?: optional { AppGraph.files.folderStats(file.id).size }
            AppGraph.auth.ensureCurrent(token)
            val video = optional { sample(file, token) }
            val meta = video?.let { optional { MediaMetaRepository.probe(it) } }
            AppGraph.auth.ensureCurrent(token)
            val draft = seed(file.name + " " + video?.name.orEmpty(), meta)
            val warnings = buildList {
                if (size == null || size <= 0) add("没有读到目录体积，请手动填写")
                if (video == null) add("没有找到可探测的视频")
                else if (meta == null) add("未读取到媒体信息，请核对标签")
            }
            draft.copy(size = size?.takeIf { it > 0 }?.let { if (it >= 1L shl 30) "%.2fG".format(Locale.US, it / 1073741824.0)
                else "%.2fM".format(Locale.US, it / 1048576.0) }.orEmpty(),
                points = prefs.points.toString(), status = if (draft.kind == "movie") "已完结" else prefs.status,
                note = listOf(draft.note, prefs.note).filter { it.isNotBlank() }.joinToString("\n").take(2000),
                warning = warnings.joinToString(" · "), sampleName = video?.name.orEmpty())
        }

        private suspend fun <T> optional(block: suspend () -> T): T? = try { block() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }

        private suspend fun sample(root: PanFile, token: String): PanFile? {
            val todo = ArrayDeque<String>()
            todo.add(root.id)
            val seen = mutableSetOf<String>()
            while (todo.isNotEmpty() && seen.size < 24) {
                val id = todo.removeFirst()
                if (!seen.add(id)) continue
                var page = 1
                for (n in 1..5) {
                    currentCoroutineContext().ensureActive()
                    AppGraph.auth.ensureCurrent(token)
                    val batch = AppGraph.files.list(id, page, SortKey.NAME, true)
                    val files = batch.files.filterNot { it.trashed || it.trashedAt > 0 || it.isSystem || com.cloud123.app.model.isSystemFolder(it.name) }
                    files.filter { !it.isFolder && fileCategoryOf(it.name) == FileCategory.VIDEO }
                        .maxByOrNull { it.size }?.let { return it }
                    files.filter { it.isFolder }.forEach { todo.add(it.id) }
                    if (!batch.hasMore) break
                    page = batch.nextPage
                }
            }
            return null
        }
    }

    fun fields(link: String, code: String, movie: JSONObject, probe: JSONObject, id: String): List<Pair<String, String>> = buildList {
        val ref = requireNotNull(parseSharedLinkForProvider(link, CloudProvider.CLOUD123)) { "请填写有效的 123 云盘分享链接" }
        add("url" to ShareApi.shareUrl(ref.shareKey, ""))
        add("code" to code.trim().ifBlank { ref.sharePwd })
        add("edit_post_id" to probe.optLong("post_id").takeIf { it > 0 }?.toString().orEmpty())
        add("size" to this@ZyDraft.size.trim())
        add("points" to points)
        add("status" to status)
        add("film_keyword" to id); add("tmdb_id" to id)
        add("douban_id" to movie.optString("id"))
        listOf("title", "year", "kind", "rating", "votes", "url").forEach { add("film_$it" to movie.optString(it)) }
        resolutions.forEach { add("resolution[]" to it) }; channels.forEach { add("channel[]" to it) }
        languages.forEach { add("sub_lang[]" to it) }
        if ("生肉" !in languages) types.forEach { add("sub_type[]" to it) }
        add("note" to note.trim())
    }
}
