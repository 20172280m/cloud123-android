package com.cloud123.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cloud123.app.core.AccountStorage
import org.json.JSONArray
import org.json.JSONObject

/** 播放历史 JSON 的纯解码结果；损坏时保留原始字节对应的文本并禁止写入。 */
internal data class PlaybackHistoryDecode(
    val records: List<PlaybackRecord>,
    val corruptRaw: String? = null,
) {
    val writable: Boolean get() = corruptRaw == null
}

internal fun decodePlaybackHistory(raw: String?): PlaybackHistoryDecode {
    if (raw == null) return PlaybackHistoryDecode(emptyList())
    return try {
        val array = JSONArray(raw)
        val rows = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val etag = item.optString("etag")
                if (etag.isEmpty()) continue
                add(
                    PlaybackRecord(
                        etag = etag,
                        fileId = item.optString("fileId"),
                        name = item.optString("name"),
                        parentId = item.optString("parentId"),
                        size = item.optLong("size", 0),
                        positionMs = item.optLong("positionMs", 0),
                        finished = item.optBoolean("finished", false),
                        introSeconds = item.optInt("introSeconds", 0),
                        introStartSeconds = item.optInt("introStartSeconds", 0),
                        outroSeconds = item.optInt("outroSeconds", 0),
                        durationMs = item.optLong("durationMs", 0),
                        subtitlesDisabled = item.optBoolean("subtitlesDisabled", false),
                        updatedAt = item.optLong("updatedAt", 0),
                    ),
                )
            }
        }
        PlaybackHistoryDecode(rows)
    } catch (_: Exception) {
        PlaybackHistoryDecode(emptyList(), corruptRaw = raw)
    }
}

/**
 * 播放进度与片头片尾持久化（单 JSON 存档，与 Android 端其余本地库同一实现方式）。
 * 超出容量的淘汰：按最近播放时间淘汰最旧的记录。
 */
class PlaybackStore(context: Context) {
    private val prefs = AccountStorage.preferences(context.applicationContext, "cloud123_playback")
    private var readFailed = false
    private var corruptRaw: String? = null
    var storageError: String = ""
        private set

    @Synchronized
    fun load(etag: String): PlaybackRecord {
        if (etag.isEmpty()) return PlaybackRecord()
        val all = readAll()
        return all.firstOrNull { it.etag == etag } ?: PlaybackRecord(etag = etag)
    }

    @Synchronized
    fun list(): List<PlaybackRecord> = readAll().filter { it.fileId.isNotEmpty() }
        .sortedByDescending { it.updatedAt }

    /** 返回 false 表示原历史损坏且已保留，当前修改未保存。 */
    @Synchronized
    fun save(record: PlaybackRecord): Boolean {
        if (record.etag.isEmpty()) return true
        val rows = readAll()
        if (readFailed) return false
        val next = rows.filterNot { it.etag == record.etag }.toMutableList()
        next += record.copy(updatedAt = System.currentTimeMillis())
        return writeAll(next.sortedByDescending { it.updatedAt }.take(MAX_ENTRIES))
    }

    @Synchronized
    fun remove(etag: String): Boolean {
        val rows = readAll()
        if (readFailed) return false
        return writeAll(rows.filterNot { it.etag == etag })
    }

    @Synchronized
    fun clear(): Boolean {
        readAll()
        if (readFailed) return false
        return try { prefs.edit().remove(KEY).commit() }
        catch (_: Exception) { false }
    }

    /** Exact corrupt JSON stays in SharedPreferences until the user copies it or explicitly clears it. */
    @Synchronized
    fun recoveryRaw(): String? = corruptRaw

    /** Called only after the UI has exposed the preserved raw JSON and received explicit confirmation. */
    @Synchronized
    fun clearCorruptHistory(): Boolean {
        if (!readFailed || corruptRaw == null) return false
        val removed = try { prefs.edit().remove(KEY).commit() } catch (_: Exception) { false }
        if (!removed) {
            storageError = "清除损坏记录失败，原数据仍保留"
            return false
        }
        readFailed = false
        corruptRaw = null
        storageError = ""
        return true
    }

    private fun readAll(): List<PlaybackRecord> {
        if (readFailed) return emptyList()
        val raw = try { prefs.getString(KEY, null) } catch (error: Exception) {
            readFailed = true
            storageError = "无法读取播放记录，禁止覆盖原数据：${error.message}"
            return emptyList()
        }
        val decoded = decodePlaybackHistory(raw)
        if (!decoded.writable) {
            readFailed = true
            corruptRaw = decoded.corruptRaw
            storageError = "播放记录 JSON 损坏；原始数据已保留。请先复制原始 JSON，或确认清除后重建。"
        }
        return decoded.records
    }

    private fun writeAll(rows: List<PlaybackRecord>): Boolean {
        if (readFailed) return false
        val array = JSONArray()
        rows.forEach { row ->
            array.put(
                JSONObject()
                    .put("etag", row.etag)
                    .put("fileId", row.fileId)
                    .put("name", row.name)
                    .put("parentId", row.parentId)
                    .put("size", row.size)
                    .put("positionMs", row.positionMs)
                    .put("finished", row.finished)
                    .put("introSeconds", row.introSeconds)
                    .put("introStartSeconds", row.introStartSeconds)
                    .put("outroSeconds", row.outroSeconds)
                    .put("durationMs", row.durationMs)
                    .put("subtitlesDisabled", row.subtitlesDisabled)
                    .put("updatedAt", row.updatedAt)
            )
        }
        return try {
            prefs.edit().putString(KEY, array.toString()).apply()
            true
        } catch (error: Exception) {
            storageError = "播放记录保存失败：${error.message}"
            false
        }
    }

    private companion object {
        const val KEY = "records"
        const val MAX_ENTRIES = 256
    }
}
