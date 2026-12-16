package com.cloud123.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 单文件播放状态：断点、看完标记、片头/片尾、文件元数据（播放记录页展示与跳回）。
 * 不读写会过期的下载直链，历史回放用 fileId 重新解析。
 * etag 是 123 网盘文件的稳定身份（同名改名不变），作记录主键。
 */
data class PlaybackRecord(
    val etag: String = "",
    val fileId: String = "",
    val name: String = "",
    val parentId: String = "",
    val size: Long = 0,
    val positionMs: Long = 0,
    val finished: Boolean = false,
    /** 片头结束秒数（从片头开始跳到这里）。 */
    val introSeconds: Int = 0,
    /** 片头开始秒数；0 = 从开头（手动标记与旧记录都是 0，在线数据有 start 时才存）。 */
    val introStartSeconds: Int = 0,
    /** 片尾距结尾秒数。 */
    val outroSeconds: Int = 0,
    val durationMs: Long = 0,
    val subtitlesDisabled: Boolean = false,
    val updatedAt: Long = 0,
)

/**
 * 播放进度与片头片尾持久化（单 JSON 存档，与 Android 端其余本地库同一实现方式）。
 * 超出容量的淘汰：按最近播放时间淘汰最旧的记录。
 */
class PlaybackStore(context: Context) {
    private val prefs = com.cloud123.app.core.AccountStorage.preferences(context.applicationContext, "cloud123_playback")

    fun load(etag: String): PlaybackRecord {
        if (etag.isEmpty()) return PlaybackRecord()
        val all = readAll()
        return all.firstOrNull { it.etag == etag } ?: PlaybackRecord(etag = etag)
    }

    fun list(): List<PlaybackRecord> = readAll().filter { it.fileId.isNotEmpty() }
        .sortedByDescending { it.updatedAt }

    fun save(record: PlaybackRecord) {
        if (record.etag.isEmpty()) return
        val rows = readAll().filterNot { it.etag == record.etag }.toMutableList()
        rows += record.copy(updatedAt = System.currentTimeMillis())
        val trimmed = rows.sortedByDescending { it.updatedAt }.take(MAX_ENTRIES)
        writeAll(trimmed)
    }

    fun remove(etag: String) {
        writeAll(readAll().filterNot { it.etag == etag })
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private fun readAll(): List<PlaybackRecord> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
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
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeAll(rows: List<PlaybackRecord>) {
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
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    private companion object {
        const val KEY = "records"
        const val MAX_ENTRIES = 256
    }
}
