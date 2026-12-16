package com.cloud123.app.ui.files

import android.content.Context
import com.cloud123.app.AppGraph
import com.cloud123.app.core.BrowserPrefs

/** 目录滚动位置持久化；列表与平铺分别记录，重启后也可恢复。 */
object BrowseScrollStore {
    data class Position(val index: Int, val offset: Int)
    private fun prefs(account: String) = com.cloud123.app.core.AccountStorage.preferences(AppGraph.appContext, BrowserPrefs.PREFS, account)
    private fun read(key: String, account: String): Position? {
        val raw = prefs(account).getString(key, null) ?: return null
        return runCatching {
            val parts = raw.split(':')
            Position(parts[0].toInt().coerceAtLeast(0), parts[1].toInt().coerceAtLeast(0))
        }.getOrNull()
    }
    private fun put(key: String, index: Int, offset: Int, account: String) {
        if (index < 0) return
        val value = "$index:${offset.coerceAtLeast(0)}"
        if (prefs(account).getString(key, null) != value) prefs(account).edit().putString(key, value).apply()
    }
    fun list(folderId: String, account: String = com.cloud123.app.core.AccountStorage.namespace): Position? = read("list:$folderId", account)
    fun grid(folderId: String, account: String = com.cloud123.app.core.AccountStorage.namespace): Position? = read("grid:$folderId", account)
    fun putList(folderId: String, index: Int, offset: Int, account: String = com.cloud123.app.core.AccountStorage.namespace) = put("list:$folderId", index, offset, account)
    fun putGrid(folderId: String, index: Int, offset: Int, account: String = com.cloud123.app.core.AccountStorage.namespace) = put("grid:$folderId", index, offset, account)
}
