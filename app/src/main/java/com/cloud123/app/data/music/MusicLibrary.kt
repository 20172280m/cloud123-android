package com.cloud123.app.data.music

import com.cloud123.app.AppGraph
import com.cloud123.app.model.PanFile
import com.cloud123.app.model.SortKey

internal data class Song(val file: PanFile, val title: String, val artist: String, val album: String, val lrc: PanFile?) {
    val id get() = file.id
    val format get() = com.cloud123.app.core.fileExtOf(file.name).uppercase()
    val lossless get() = MusicFormats.isLossless(file.name)
}

internal data class Lyric(val ms: Long, val text: String)

internal object MusicLibrary {
    private val number = Regex("""^\d{1,3}[\s._-]+""")
    private val timestamp = Regex("""\[(\d{1,4}):([0-5]?\d)(?:[.:](\d{1,3}))?]""")
    private val offset = Regex("""(?i)\[offset:\s*([+-]?\d{1,8})\s*]""")

    fun lyrics(raw: String): List<Lyric> {
        val delta = offset.find(raw)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val result = mutableListOf<Lyric>()
        for (line in raw.lineSequence()) {
            val text = timestamp.replace(line, "").trim().take(600)
            if (text.isEmpty()) continue
            for (tag in timestamp.findAll(line)) {
                val (minutes, seconds, fraction) = tag.destructured
                val time = minutes.toLong() * 60_000 + seconds.toLong() * 1000 + fraction.padEnd(3, '0').toLong()
                result += Lyric((time + delta).coerceAtLeast(0), text)
                if (result.size >= 5000) break
            }
            if (result.size >= 5000) break
        }
        if (result.isNotEmpty()) return result.sortedBy { it.ms }.groupBy { it.ms }.map { (ms, lines) ->
            Lyric(ms, lines.map { it.text }.distinct().joinToString("\n").take(1200))
        }
        // 内嵌歌词常是无时间戳纯文本：按行展示，时间仅作粗略滚动定位。
        return raw.lineSequence().map { it.trim().take(600) }.filter { it.isNotEmpty() }
            .take(5000).mapIndexed { index, text -> Lyric(index * 5000L, text) }.toList()
    }

    fun songs(files: List<PanFile>, folder: String): List<Song> {
        fun base(f: PanFile) = f.name.substringBeforeLast('.').trim().replace(number, "").trim()
        // 歌词文件名常与音频差曲序、歌手前缀或标点：归一化后匹配，再按歌名包含匹配。
        fun norm(text: String) = text.lowercase().replace(Regex("[\\s._\\-()（）\\[\\]【】]"), "")
        val live = files.filterNot { it.isFolder || it.trashed || it.trashedAt > 0 }
        val lyricFiles = live.filter { it.name.trim().endsWith(".lrc", true) }
        fun lyricFor(file: PanFile, title: String): PanFile? {
            val sameFolder = lyricFiles.filter { it.parentId == file.parentId }
            val fileNorm = norm(base(file))
            sameFolder.firstOrNull { norm(base(it)) == fileNorm }?.let { return it }
            val titleNorm = norm(title)
            if (titleNorm.length < 2) return null
            return sameFolder.firstOrNull { norm(base(it)) == titleNorm }
                ?: sameFolder.firstOrNull { val n = norm(base(it)); n.endsWith(titleNorm) || titleNorm.endsWith(n) && n.length >= 2 }
        }
        return live.filter { MusicFormats.isAudio(it.name) }.distinctBy { it.id }.map { file ->
            val name = base(file).ifBlank { file.name }
            val split = name.indexOf(" - ").takeIf { it > 0 && it + 3 < name.length }
            val title = split?.let { name.substring(it + 3).trim() } ?: name
            Song(file, title,
                split?.let { name.substring(0, it).trim() } ?: "未知艺术家",
                folder.ifBlank { "未知专辑" }, lyricFor(file, title))
        }
    }

    data class Scan(
        val tracks: List<Song>,
        val folders: Int,
        val truncated: Boolean,
        val failures: Int,
        val files: Int = 0,
        val encrypted: Int = 0,
        val skippedFolders: Int = 0,
    )

    suspend fun scan(
        id: String,
        name: String,
        progress: (Int, Int) -> Unit,
        onUpdate: (Scan) -> Unit = {},
    ): Scan {
        val token = AppGraph.auth.requireToken()
        return MusicScanner(
            listPage = { folderId, page ->
                AppGraph.auth.ensureCurrent(token)
                AppGraph.files.list(folderId, page, SortKey.NAME, true)
                    .also { AppGraph.auth.ensureCurrent(token) }
            },
            checkSession = { AppGraph.auth.ensureCurrent(token) },
        ).scan(id, name, progress, onUpdate)
    }
}
