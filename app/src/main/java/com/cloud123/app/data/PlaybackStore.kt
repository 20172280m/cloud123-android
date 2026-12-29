package com.cloud123.app.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.cloud123.app.core.AccountStorage
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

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
        // Strict JSON: org.json leniently parses unquoted tokens (e.g. [broken]) and
        // optJSONObject would skip them, silently treating corrupt storage as valid.
        val array = Json.parseToJsonElement(raw) as? JsonArray
            ?: return PlaybackHistoryDecode(emptyList(), corruptRaw = raw)
        val rows = buildList {
            for (element in array) {
                val item = element as? JsonObject
                    ?: return PlaybackHistoryDecode(emptyList(), corruptRaw = raw)
                fun text(key: String): String =
                    (item[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
                fun long(key: String): Long = (item[key] as? JsonPrimitive)
                    ?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() } ?: 0L
                fun int(key: String): Int = (item[key] as? JsonPrimitive)
                    ?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() } ?: 0
                fun bool(key: String): Boolean = (item[key] as? JsonPrimitive)
                    ?.let { it.booleanOrNull ?: it.contentOrNull?.toBooleanStrictOrNull() } ?: false
                val etag = text("etag")
                if (etag.isEmpty()) continue
                add(
                    PlaybackRecord(
                        etag = etag,
                        fileId = text("fileId"),
                        name = text("name"),
                        parentId = text("parentId"),
                        size = long("size"),
                        positionMs = long("positionMs"),
                        finished = bool("finished"),
                        introSeconds = int("introSeconds"),
                        introStartSeconds = int("introStartSeconds"),
                        outroSeconds = int("outroSeconds"),
                        durationMs = long("durationMs"),
                        subtitlesDisabled = bool("subtitlesDisabled"),
                        updatedAt = long("updatedAt"),
                    ),
                )
            }
        }
        val byEtag = linkedMapOf<String, PlaybackRecord>()
        for (row in rows) {
            val prev = byEtag[row.etag]
            if (prev == null || row.updatedAt >= prev.updatedAt) {
                byEtag[row.etag] = row
            }
        }
        PlaybackHistoryDecode(byEtag.values.toList())
    } catch (_: Exception) {
        PlaybackHistoryDecode(emptyList(), corruptRaw = raw)
    }
}

/**
 * 播放进度与片头片尾持久化（单 JSON 存档，与 Android 端其余本地库同一实现方式）。
 * 超出容量的淘汰：按最近播放时间淘汰最旧的记录。
 */
class PlaybackStore(context: Context, account: String = AccountStorage.namespace) {
    private val prefs = AccountStorage.preferences(context.applicationContext, "cloud123_playback", account)
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision
    private var lastReadFailed = false
    private var corruptRaw: String? = null
    var storageError: String = ""
        private set

    private val isBlockedByReadError: Boolean
        get() = lastReadFailed || corruptRaw != null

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
        if (isBlockedByReadError) return false
        val next = rows.filterNot { it.etag == record.etag }.toMutableList()
        next += record.copy(updatedAt = System.currentTimeMillis())
        return writeAll(next.sortedByDescending { it.updatedAt }.take(MAX_ENTRIES))
    }

    @Synchronized
    fun remove(etag: String): Boolean {
        val rows = readAll()
        if (isBlockedByReadError) return false
        return writeAll(rows.filterNot { it.etag == etag })
    }

    @Synchronized
    fun clear(): Boolean {
        readAll()
        if (isBlockedByReadError) return false
        val previous = try { prefs.getString(KEY, null) } catch (error: Exception) {
            storageError = "无法读取播放记录，未清除：${error.message}"
            return false
        }
        val removed = try { prefs.edit().remove(KEY).commit() } catch (_: Exception) { false }
        if (removed) {
            storageError = ""
            _revision.value = _revision.value + 1L
            return true
        }
        val restored = restoreRaw(previous)
        storageError = "播放记录清除失败，原数据仍保留" + if (restored) "" else "；旧数据回写也未确认，请保留备份"
        return false
    }

    /** Exact corrupt JSON stays in SharedPreferences until the user copies it or explicitly clears it. */
    @Synchronized
    fun recoveryRaw(): String? = corruptRaw

    /** Called only after the UI has exposed the preserved raw JSON and received explicit confirmation. */
    @Synchronized
    fun clearCorruptHistory(): Boolean {
        if (corruptRaw == null) return false
        val removed = try { prefs.edit().remove(KEY).commit() } catch (_: Exception) { false }
        if (!removed) {
            val restored = restoreRaw(corruptRaw)
            storageError = "清除损坏记录失败，原数据仍保留" + if (restored) "" else "；旧数据回写也未确认，请保留备份"
            return false
        }
        lastReadFailed = false
        corruptRaw = null
        storageError = ""
        _revision.value = _revision.value + 1L
        return true
    }

    private fun readAll(): List<PlaybackRecord> {
        val hadTransientReadError = lastReadFailed
        lastReadFailed = false
        if (corruptRaw != null) return emptyList()
        val raw = try { prefs.getString(KEY, null) } catch (error: Exception) {
            lastReadFailed = true
            storageError = "无法读取播放记录，禁止覆盖原数据：${error.message}"
            return emptyList()
        }
        val decoded = decodePlaybackHistory(raw)
        if (!decoded.writable) {
            corruptRaw = decoded.corruptRaw
            storageError = "播放记录 JSON 损坏；原始数据已保留。请先复制原始 JSON，或确认清除后重建。"
            return emptyList()
        }
        if (hadTransientReadError) storageError = ""
        return decoded.records
    }

    private fun writeAll(rows: List<PlaybackRecord>): Boolean {
        if (isBlockedByReadError) return false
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
        val previous = try { prefs.getString(KEY, null) } catch (error: Exception) {
            storageError = "无法读取播放记录，修改未保存：${error.message}"
            return false
        }
        val saved = try { prefs.edit().putString(KEY, array.toString()).commit() } catch (_: Exception) { false }
        if (saved) {
            storageError = ""
            _revision.value = _revision.value + 1L
            return true
        }
        val restored = restoreRaw(previous)
        storageError = "播放记录保存失败" + if (restored) "，原数据已恢复" else "，旧数据回写也未确认，请保留备份"
        return false
    }

    private fun restoreRaw(raw: String?): Boolean = try {
        val editor = prefs.edit()
        if (raw == null) editor.remove(KEY) else editor.putString(KEY, raw)
        editor.commit()
    } catch (_: Exception) { false }

    private companion object {
        const val KEY = "records"
        const val MAX_ENTRIES = 256
    }
}
