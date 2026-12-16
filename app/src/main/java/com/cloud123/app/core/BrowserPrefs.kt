package com.cloud123.app.core

import android.content.Context
import com.cloud123.app.AppGraph
import com.cloud123.app.model.Crumb
import com.cloud123.app.model.SortKey
import com.cloud123.app.model.rootCrumb
import org.json.JSONArray
import org.json.JSONObject

/** 浏览偏好独立于登录凭据：逐目录排序、显示方式、最近的普通云盘路径。 */
object BrowserPrefs {
    const val PREFS = "cloud123_browser"
    private fun prefs(account: String) = AccountStorage.preferences(AppGraph.appContext, PREFS, account)

    fun sort(folderId: String, account: String = AccountStorage.namespace): Pair<SortKey, Boolean>? {
        val raw = prefs(account).getString("sort:$folderId", null) ?: return null
        return runCatching {
            val parts = raw.split(':')
            SortKey.valueOf(parts[0]) to parts[1].toBooleanStrict()
        }.getOrNull()
    }

    fun saveSort(folderId: String, key: SortKey, ascending: Boolean, account: String = AccountStorage.namespace) {
        prefs(account).edit().putString("sort:$folderId", "${key.name}:$ascending").apply()
    }

    var tiled: Boolean
        get() = tiled(AccountStorage.namespace)
        set(value) { saveTiled(value, AccountStorage.namespace) }
    fun tiled(account: String): Boolean = prefs(account).getBoolean("tiled", false)
    fun saveTiled(value: Boolean, account: String) { prefs(account).edit().putBoolean("tiled", value).apply() }

    fun crumbs(account: String = AccountStorage.namespace): List<Crumb> = runCatching {
        val array = JSONArray(prefs(account).getString("crumbs", "[]"))
        val result = (0 until array.length()).map {
            val row = array.getJSONObject(it)
            Crumb(row.getString("id"), row.getString("name"))
        }
        result.takeIf { it.isNotEmpty() && it.first().id == "0" && it.size <= 128 }
            ?: listOf(rootCrumb())
    }.getOrDefault(listOf(rootCrumb()))

    fun saveCrumbs(crumbs: List<Crumb>, account: String = AccountStorage.namespace) {
        // 不保存保险箱的独立根路径。
        if (crumbs.firstOrNull()?.id != "0") return
        val array = JSONArray()
        crumbs.take(128).forEach { array.put(JSONObject().put("id", it.id).put("name", it.name)) }
        prefs(account).edit().putString("crumbs", array.toString()).apply()
    }
}
