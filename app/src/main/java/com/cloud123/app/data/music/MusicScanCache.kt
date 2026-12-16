package com.cloud123.app.data.music

import android.content.Context
import android.util.AtomicFile
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.data.BoundedInput
import com.cloud123.app.model.PanFile
import org.json.JSONArray
import org.json.JSONObject

/** Account-partitioned cache for the last completed music scan. Temporary playback URLs are omitted. */
internal object MusicScanCache {
    private const val MAX_BYTES = 32L * 1024L * 1024L
    private val lock = Any()

    fun load(context: Context, rootId: String): MusicLibrary.Scan? = synchronized(lock) {
        val file = AccountStorage.musicScanFile(context)
        if (!file.exists()) return@synchronized null
        try {
            val bytes = AtomicFile(file).openRead().use { BoundedInput.read(it, MAX_BYTES) }
            MusicScanCacheCodec.decode(bytes.toString(Charsets.UTF_8), rootId)
        } catch (_: Exception) {
            // A partial or old cache is disposable; the normal scan is the source of truth.
            runCatching { AtomicFile(file).delete() }
            null
        }
    }

    fun save(context: Context, rootId: String, scan: MusicLibrary.Scan) = synchronized(lock) {
        val bytes = MusicScanCacheCodec.encode(rootId, scan)
        val file = AccountStorage.musicScanFile(context)
        val atomic = AtomicFile(file)
        val output = atomic.startWrite()
        try {
            output.write(bytes)
            atomic.finishWrite(output)
        } catch (error: Exception) {
            atomic.failWrite(output)
            throw error
        }
    }
}

/** JSON codec is pure enough to verify without Android storage or a network account. */
internal object MusicScanCacheCodec {
    private const val VERSION = 1
    private const val MAX_TRACKS = 20_000
    private const val MAX_BYTES = 32L * 1024L * 1024L

    fun encode(rootId: String, scan: MusicLibrary.Scan): ByteArray {
        require(validRootId(rootId)) { "音乐缓存目录ID无效" }
        require(scan.tracks.size <= MAX_TRACKS) { "音乐缓存超过曲目上限" }
        val tracks = JSONArray()
        scan.tracks.forEach { song ->
            val row = JSONObject()
                .put("file", encodeFile(song.file))
                .put("title", song.title)
                .put("artist", song.artist)
                .put("album", song.album)
                .put("lrc", song.lrc?.let(::encodeFile) ?: JSONObject.NULL)
            tracks.put(row)
        }
        val text = JSONObject()
            .put("version", VERSION)
            .put("rootId", rootId)
            .put("folders", scan.folders.coerceAtLeast(0))
            .put("truncated", scan.truncated)
            .put("failures", scan.failures.coerceAtLeast(0))
            .put("files", scan.files.coerceAtLeast(0))
            .put("encrypted", scan.encrypted.coerceAtLeast(0))
            .put("skippedFolders", scan.skippedFolders.coerceAtLeast(0))
            .put("tracks", tracks)
            .toString()
            .toByteArray(Charsets.UTF_8)
        require(text.size.toLong() <= MAX_BYTES) { "音乐缓存超过32MiB上限" }
        return text
    }

    fun decode(text: String, expectedRootId: String): MusicLibrary.Scan? {
        require(text.toByteArray(Charsets.UTF_8).size.toLong() <= MAX_BYTES) { "音乐缓存超过32MiB上限" }
        val root = JSONObject(text)
        if (root.optInt("version") != VERSION || root.optString("rootId") != expectedRootId) return null
        val tracksArray = root.optJSONArray("tracks") ?: return null
        require(tracksArray.length() <= MAX_TRACKS) { "音乐缓存曲目数无效" }
        val songs = ArrayList<Song>(tracksArray.length())
        val ids = mutableSetOf<String>()
        for (index in 0 until tracksArray.length()) {
            val row = tracksArray.optJSONObject(index) ?: error("音乐缓存曲目无效")
            val file = decodeFile(row.optJSONObject("file") ?: error("音乐缓存文件信息缺失"))
            require(MusicFormats.isAudio(file.name) && ids.add(file.id)) { "音乐缓存包含无效或重复曲目" }
            val lrc = if (row.isNull("lrc")) null else decodeFile(row.getJSONObject("lrc"))
            songs += Song(
                file = file,
                title = row.optString("title").take(4096),
                artist = row.optString("artist").take(4096),
                album = row.optString("album").take(4096),
                lrc = lrc,
            )
        }
        return MusicLibrary.Scan(
            tracks = songs,
            folders = root.optInt("folders").coerceAtLeast(0),
            truncated = root.optBoolean("truncated"),
            failures = root.optInt("failures").coerceAtLeast(0),
            files = root.optInt("files").coerceAtLeast(0),
            encrypted = root.optInt("encrypted").coerceAtLeast(0),
            skippedFolders = root.optInt("skippedFolders").coerceAtLeast(0),
        )
    }

    private fun encodeFile(file: PanFile): JSONObject = JSONObject()
        .put("id", file.id)
        .put("name", file.name)
        .put("isFolder", file.isFolder)
        .put("size", file.size.coerceAtLeast(0))
        .put("downloadSize", file.downloadSize.coerceAtLeast(0))
        .put("modifiedAt", file.modifiedAt.coerceAtLeast(0))
        .put("createdAt", file.createdAt.coerceAtLeast(0))
        .put("isSystem", file.isSystem)
        .put("parentId", file.parentId)
        .put("etag", file.etag)
        .put("s3KeyFlag", file.s3KeyFlag)
        // CDN download/preview URLs can expire; always resolve them again on playback.
        .put("downloadUrl", "")
        .put("thumbnail", file.thumbnail.take(8192))
        .put("directLink", file.directLink)
        .put("liveSize", file.liveSize.coerceAtLeast(0))
        .put("liveLink", "")
        .put("trashedAt", file.trashedAt.coerceAtLeast(0))
        .put("folderSize", file.folderSize ?: JSONObject.NULL)
        .put("folderFileCount", file.folderFileCount ?: JSONObject.NULL)
        .put("folderDirCount", file.folderDirCount ?: JSONObject.NULL)
        .put("trashed", file.trashed)

    private fun decodeFile(row: JSONObject): PanFile {
        val id = row.optString("id")
        val name = row.optString("name")
        require(id.isNotBlank() && id.length <= 64 && name.isNotBlank() && name.length <= 4096) {
            "音乐缓存文件ID或名称无效"
        }
        return PanFile(
            id = id,
            name = name,
            isFolder = row.optBoolean("isFolder"),
            size = row.optLong("size").coerceAtLeast(0),
            downloadSize = row.optLong("downloadSize").coerceAtLeast(0),
            modifiedAt = row.optLong("modifiedAt").coerceAtLeast(0),
            createdAt = row.optLong("createdAt").coerceAtLeast(0),
            isSystem = row.optBoolean("isSystem"),
            parentId = row.optString("parentId"),
            etag = row.optString("etag").take(4096),
            s3KeyFlag = row.optString("s3KeyFlag").take(4096),
            downloadUrl = "",
            thumbnail = row.optString("thumbnail").take(8192),
            directLink = row.optInt("directLink"),
            liveSize = row.optLong("liveSize").coerceAtLeast(0),
            liveLink = "",
            trashedAt = row.optLong("trashedAt").coerceAtLeast(0),
            folderSize = row.nullableLong("folderSize"),
            folderFileCount = row.nullableLong("folderFileCount"),
            folderDirCount = row.nullableLong("folderDirCount"),
            trashed = row.optBoolean("trashed"),
        )
    }

    private fun JSONObject.nullableLong(key: String): Long? = if (isNull(key)) null else optLong(key)

    private fun validRootId(id: String): Boolean =
        id.toLongOrNull()?.let { it >= 0 && id == it.toString() } == true
}
