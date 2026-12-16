package com.cloud123.app.core

import android.content.Context
import org.json.JSONArray

/** 搜索历史：最多 10 条，最新在前，按鸿蒙 SearchHistoryStore 的口径去重。 */
class SearchHistoryStore(context: Context) {
    private val prefs = com.cloud123.app.core.AccountStorage.preferences(context, "search_history")

    fun terms(): List<String> {
        val raw = prefs.getString(KEY, "[]").orEmpty()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    array.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun record(term: String): List<String> {
        val text = term.trim()
        if (text.isEmpty()) return terms()
        val next = (listOf(text) + terms().filterNot { it.equals(text, ignoreCase = true) }).take(MAX)
        prefs.edit().putString(KEY, JSONArray(next).toString()).apply()
        return next
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private companion object {
        const val KEY = "terms"
        const val MAX = 10
    }
}
