package com.cloud123.app.core

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.json.JSONArray

internal data class SearchHistoryDecode(
    val terms: List<String>,
    val corruptRaw: String? = null,
) {
    val valid: Boolean get() = corruptRaw == null
}

internal fun decodeSearchHistory(raw: String?): SearchHistoryDecode {
    if (raw == null) return SearchHistoryDecode(emptyList())
    return try {
        // Strict JSON: org.json leniently parses unquoted tokens (e.g. [broken]) as
        // strings, which would silently treat corrupt storage as valid history.
        val array = Json.parseToJsonElement(raw) as? JsonArray
            ?: return SearchHistoryDecode(emptyList(), corruptRaw = raw)
        val terms = buildList {
            for (element in array) {
                val value = (element as? JsonPrimitive)?.takeIf { it.isString }?.content
                    ?: return SearchHistoryDecode(emptyList(), corruptRaw = raw)
                value.takeIf { it.isNotBlank() }?.let(::add)
            }
        }
        SearchHistoryDecode(terms)
    } catch (_: Exception) {
        SearchHistoryDecode(emptyList(), corruptRaw = raw)
    }
}

/** 搜索历史：最多 10 条，最新在前，按鸿蒙 SearchHistoryStore 的口径去重。 */
class SearchHistoryStore(context: Context) {
    private val prefs = AccountStorage.preferences(context, "search_history")
    private var readFailed = false
    private var corruptRaw: String? = null
    var storageError: String = ""
        private set

    @Synchronized
    fun terms(): List<String> {
        if (readFailed) return emptyList()
        val raw = try { prefs.getString(KEY, null) } catch (error: Exception) {
            readFailed = true
            storageError = "搜索历史读取失败，原始数据未覆盖：${error.message}"
            return emptyList()
        }
        val decoded = decodeSearchHistory(raw)
        if (decoded.corruptRaw != null) {
            readFailed = true
            corruptRaw = decoded.corruptRaw
            storageError = "搜索历史 JSON 损坏；原始数据已保留。请先复制或确认清除后重建。"
        }
        return decoded.terms
    }

    /** Corrupt storage is never replaced by a newly typed term. */
    @Synchronized
    fun record(term: String): List<String> {
        val text = term.trim()
        val existing = terms()
        if (readFailed || text.isEmpty()) return existing
        val next = (listOf(text) + existing.filterNot { it.equals(text, ignoreCase = true) }).take(MAX)
        val saved = try { prefs.edit().putString(KEY, JSONArray(next).toString()).commit() } catch (_: Exception) { false }
        if (!saved) {
            storageError = "搜索历史保存失败，修改结果未确认"
            return existing
        }
        storageError = ""
        return next
    }

    @Synchronized
    fun clear(): Boolean {
        terms()
        if (readFailed) return false
        val saved = try { prefs.edit().remove(KEY).commit() } catch (_: Exception) { false }
        if (!saved) storageError = "搜索历史清除失败，数据仍保留"
        return saved
    }

    @Synchronized
    fun recoveryRaw(): String? = corruptRaw

    /** Explicit recovery after the UI has offered a copy of the preserved original value. */
    @Synchronized
    fun clearCorruptHistory(): Boolean {
        if (!readFailed || corruptRaw == null) return false
        val saved = try { prefs.edit().remove(KEY).commit() } catch (_: Exception) { false }
        if (!saved) {
            storageError = "清除损坏搜索历史失败，原始数据仍保留"
            return false
        }
        readFailed = false
        corruptRaw = null
        storageError = ""
        return true
    }

    private companion object {
        const val KEY = "terms"
        const val MAX = 10
    }
}
