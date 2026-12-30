package com.cloud123.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import android.util.AtomicFile

/** 媒体库中的一个可播放文件（电影本体或剧集单集）。 */
@kotlinx.serialization.Serializable
data class LibraryFile(
    val id: String,
    val name: String,
    val etag: String,
    val parentId: String,
    val size: Long,
    val season: Int = 0,
    val episode: Int = 0,
)

/**
 * 媒体库条目：一次 TMDB 匹配的产物。
 * `key` 为稳定身份（文件夹 f: / 单文件 m:），重扫时沿用；`files` 存电影本体或整季剧集。
 */
@kotlinx.serialization.Serializable
data class LibraryItem(
    val key: String,
    val tmdbId: Int,
    val mediaType: String,
    val title: String,
    val originalTitle: String,
    val year: String,
    val posterPath: String,
    val backdropPath: String,
    val overview: String,
    val rating: Double,
    val genres: String,
    val runtimeMinutes: Int,
    val seasonCount: Int,
    val collectionName: String,
    val folderId: String,
    val folderName: String,
    val parentId: String,
    val isFolder: Boolean,
    val files: List<LibraryFile>,
    val addedAt: Long,
    val updatedAt: Long,
) {
    val fileCount: Int get() = files.size
    val firstFile: LibraryFile? get() = files.minWithOrNull(compareBy({ it.season }, { it.episode }, { it.name }))
}

/**
 * 媒体库本地存档：整库单 JSON 文件，写入走临时文件 + rename，避免半截文件。
 * 与播放记录一样不引入数据库，几千条规模下读写都在几十毫秒内。
 */
class MediaLibraryStore(
    context: Context,
    account: String = com.cloud123.app.core.AccountStorage.namespace,
) {
    private val app = context.applicationContext
    private val file = com.cloud123.app.core.AccountStorage.mediaLibraryFile(app, account)
    private val prefs = com.cloud123.app.core.AccountStorage.preferences(app, "cloud123_media_library", account)

    fun load(): List<LibraryItem> = synchronized(FILE_LOCK) {
        if (!file.exists() && !File(file.path + ".bak").exists()) return@synchronized emptyList()
        val raw = AtomicFile(file).openRead().use { BoundedInput.read(it, BackupStore.MAX_BACKUP_BYTES.toLong()).toString(Charsets.UTF_8) }
        BackupValidation.validate("cloud123_media_library", "library_items", raw)
        run {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index) ?: continue
                    val key = item.optString("key")
                    if (key.isEmpty()) continue
                    val filesArray = item.optJSONArray("files") ?: JSONArray()
                    val files = buildList {
                        for (fileIndex in 0 until filesArray.length()) {
                            val row = filesArray.optJSONObject(fileIndex) ?: continue
                            val id = row.optString("id")
                            if (id.isEmpty()) continue
                            add(
                                LibraryFile(
                                    id = id,
                                    name = row.optString("name"),
                                    etag = row.optString("etag"),
                                    parentId = row.optString("parentId"),
                                    size = row.optLong("size", 0),
                                    season = row.optInt("season", 0),
                                    episode = row.optInt("episode", 0),
                                )
                            )
                        }
                    }
                    add(
                        LibraryItem(
                            key = key,
                            tmdbId = item.optInt("tmdbId", 0),
                            mediaType = item.optString("mediaType", "movie"),
                            title = item.optString("title"),
                            originalTitle = item.optString("originalTitle"),
                            year = item.optString("year"),
                            posterPath = item.optString("posterPath"),
                            backdropPath = item.optString("backdropPath"),
                            overview = item.optString("overview"),
                            rating = item.optDouble("rating", 0.0),
                            genres = item.optString("genres"),
                            runtimeMinutes = item.optInt("runtimeMinutes", 0),
                            seasonCount = item.optInt("seasonCount", 0),
                            collectionName = item.optString("collectionName"),
                            folderId = item.optString("folderId"),
                            folderName = item.optString("folderName"),
                            parentId = item.optString("parentId"),
                            isFolder = item.optBoolean("isFolder", false),
                            files = files,
                            addedAt = item.optLong("addedAt", 0),
                            updatedAt = item.optLong("updatedAt", 0),
                        )
                    )
                }
            }
        }
    }

    private val revisionKey: String = file.absolutePath

    private fun currentRevision(): Long = revisions[revisionKey] ?: 0L
    private fun bumpRevision() { revisions[revisionKey] = currentRevision() + 1L }

    fun snapshot(): Pair<Long, List<LibraryItem>> = synchronized(FILE_LOCK) { currentRevision() to load() }

    /** 扫描基于旧快照；期间手工修改/导入/清空后必须停止，不能回写旧结果。 */
    fun saveIfUnchanged(items: List<LibraryItem>, expectedRevision: Long): Long = synchronized(FILE_LOCK) {
        check(currentRevision() == expectedRevision) { "媒体库已被导入或手工修改，本次扫描已停止，请重新扫描" }
        save(items)
        currentRevision()
    }

    fun update(transform: (List<LibraryItem>) -> List<LibraryItem>) = synchronized(FILE_LOCK) { save(transform(load())) }

    fun save(items: List<LibraryItem>) = synchronized(FILE_LOCK) {
        val array = JSONArray()
        items.forEach { item ->
            val files = JSONArray()
            item.files.forEach { row ->
                files.put(
                    JSONObject()
                        .put("id", row.id)
                        .put("name", row.name)
                        .put("etag", row.etag)
                        .put("parentId", row.parentId)
                        .put("size", row.size)
                        .put("season", row.season)
                        .put("episode", row.episode)
                )
            }
            array.put(
                JSONObject()
                    .put("key", item.key)
                    .put("tmdbId", item.tmdbId)
                    .put("mediaType", item.mediaType)
                    .put("title", item.title)
                    .put("originalTitle", item.originalTitle)
                    .put("year", item.year)
                    .put("posterPath", item.posterPath)
                    .put("backdropPath", item.backdropPath)
                    .put("overview", item.overview)
                    .put("rating", item.rating)
                    .put("genres", item.genres)
                    .put("runtimeMinutes", item.runtimeMinutes)
                    .put("seasonCount", item.seasonCount)
                    .put("collectionName", item.collectionName)
                    .put("folderId", item.folderId)
                    .put("folderName", item.folderName)
                    .put("parentId", item.parentId)
                    .put("isFolder", item.isFolder)
                    .put("files", files)
                    .put("addedAt", item.addedAt)
                    .put("updatedAt", item.updatedAt)
            )
        }
        val text = array.toString()
        require(text.toByteArray(Charsets.UTF_8).size <= BackupStore.MAX_BACKUP_BYTES) { "媒体库超过32MiB存储上限" }
        BackupValidation.validate("cloud123_media_library", "library_items", text)
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try { stream.write(text.toByteArray(Charsets.UTF_8)); atomic.finishWrite(stream); bumpRevision() }
        catch (error: Exception) { atomic.failWrite(stream); throw error }
        check(prefs.edit().putLong(KEY_LAST_SCAN, System.currentTimeMillis()).commit()) { "媒体库已保存，但扫描时间写入失败" }
    }

    fun lastScanAt(): Long = prefs.getLong(KEY_LAST_SCAN, 0)

    /** 首次进入媒体库时只自动扫一次，失败也不反复重试。 */
    fun autoScanAttempted(): Boolean = prefs.getBoolean(KEY_AUTO_SCAN, false)

    fun markAutoScanAttempted() {
        prefs.edit().putBoolean(KEY_AUTO_SCAN, true).apply()
    }

    fun clear() = synchronized(FILE_LOCK) {
        AtomicFile(file).delete()
        bumpRevision()
        prefs.edit().remove(KEY_LAST_SCAN).remove(KEY_AUTO_SCAN).apply()
    }

    fun remove(key: String) {
        update { items -> items.filterNot { it.key == key } }
    }

    companion object {
        internal val FILE_LOCK = Any()
        /** Ordinary writes are scoped by media-library file; account switches explicitly invalidate live scans. */
        private val revisions = mutableMapOf<String, Long>()
        internal fun externalWrite() = synchronized(FILE_LOCK) {
            revisions.keys.toList().forEach { key -> revisions[key] = (revisions[key] ?: 0L) + 1L }
        }
        const val KEY_LAST_SCAN = "last_scan_at"
        const val KEY_AUTO_SCAN = "auto_scan_attempted"
    }
}
