package com.cloud123.app.data

import com.cloud123.app.AppGraph

/**
 * 文件夹递归大小持久化缓存：
 * - 写入本机 SharedPreferences，默认长期保留（不随 1 小时过期），减少打开目录时的重复递归统计与网盘接口压力；
 * - 仅在用户手动刷新、目录变更或主动清缓存时失效重算；最多保留 [LIMIT] 个目录，按写入时间淘汰最旧记录。
 */
object FolderSizeStore {
    private const val PREFS = "folder_sizes"
    private const val LIMIT = 2000
    const val FAILURE_RETRY_MILLIS = 60L * 60L * 1000L

    private fun prefs(account: String) = com.cloud123.app.core.AccountStorage.preferences(AppGraph.appContext, PREFS, account)

    fun get(fileId: String, account: String = com.cloud123.app.core.AccountStorage.namespace): Long? {
        val value = prefs(account).getLong(fileId, -1L)
        return value.takeIf { it >= 0 }
    }

    /** 目录内文件数 / 文件夹数；旧缓存只有大小，返回 null。 */
    fun counts(fileId: String, account: String = com.cloud123.app.core.AccountStorage.namespace): Pair<Long, Long>? {
        if (get(fileId, account) == null) return null
        val files = prefs(account).getLong("$fileId:files", -1L)
        val dirs = prefs(account).getLong("$fileId:dirs", -1L)
        return if (files >= 0 && dirs >= 0) files to dirs else null
    }

    fun put(fileId: String, size: Long, files: Long = -1L, dirs: Long = -1L, account: String = com.cloud123.app.core.AccountStorage.namespace) {
        val store = prefs(account)
        val all = store.all
        val editor = store.edit().putLong(fileId, size).putLong("$fileId:at", System.currentTimeMillis())
        if (files >= 0) editor.putLong("$fileId:files", files)
        if (dirs >= 0) editor.putLong("$fileId:dirs", dirs)
        val folderIds = all.keys.filterNot { it.contains(':') || it == fileId }
        val excess = folderIds.size + 1 - LIMIT
        if (excess > 0) {
            // 按写入时间从旧到新淘汰，保留最常用/最新统计的目录。
            val toEvict = folderIds.sortedBy { id -> (all["$id:at"] as? Number)?.toLong() ?: 0L }.take(excess)
            toEvict.forEach { oldId ->
                editor.remove(oldId).remove("$oldId:at").remove("$oldId:files").remove("$oldId:dirs")
            }
        }
        editor.apply()
    }

    fun remove(fileId: String, account: String = com.cloud123.app.core.AccountStorage.namespace) =
        prefs(account).edit().remove(fileId).remove("$fileId:at").remove("$fileId:files").remove("$fileId:dirs").apply()

    fun removeAll(fileIds: Collection<String>, account: String = com.cloud123.app.core.AccountStorage.namespace) {
        if (fileIds.isEmpty()) return
        val editor = prefs(account).edit()
        fileIds.forEach { id ->
            editor.remove(id).remove("$id:at").remove("$id:files").remove("$id:dirs")
        }
        editor.apply()
    }

    fun clear(account: String = com.cloud123.app.core.AccountStorage.namespace) = prefs(account).edit().clear().apply()
}

internal fun isFolderSizeCacheFresh(savedAt: Long, now: Long): Boolean = savedAt >= 0 && now >= 0
