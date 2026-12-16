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
        return result.sortedBy { it.ms }.groupBy { it.ms }.map { (ms, lines) ->
            Lyric(ms, lines.map { it.text }.distinct().joinToString("\n").take(1200))
        }
    }

    fun songs(files: List<PanFile>, folder: String): List<Song> {
        fun key(f: PanFile) = f.parentId to f.name.substringBeforeLast('.').lowercase()
        val live = files.filterNot { it.isFolder || it.trashed || it.trashedAt > 0 }
        val lyrics = live.filter { it.name.endsWith(".lrc", true) }.associateBy(::key)
        return live.filter { MusicFormats.isAudio(it.name) }.distinctBy { it.id }.map { file ->
            val name = file.name.substringBeforeLast('.').trim().replace(number, "").trim().ifBlank { file.name }
            val split = name.indexOf(" - ").takeIf { it > 0 && it + 3 < name.length }
            Song(file, split?.let { name.substring(it + 3).trim() } ?: name,
                split?.let { name.substring(0, it).trim() } ?: "未知艺术家",
                folder.ifBlank { "未知专辑" }, lyrics[key(file)])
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
