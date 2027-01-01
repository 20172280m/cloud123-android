package com.cloud123.app.data

import android.content.Context
import com.cloud123.app.core.LumenCredentialStore
import com.cloud123.app.data.pan115.LegacyGroups
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** 光影阁仅开放可迁移的字段。站点不同且本机已登录时禁止凭证跟随换站。 */
internal object PortablePluginData {
    private val lumenKeys = buildSet {
        addAll(listOf("base_url", "transfer_mode", "target_folder_count", "target_folder_id", "target_folder_name",
            "secondary_target_folder_id", "secondary_target_folder_name"))
        for (i in 2..4) { add("target_folder_id_$i"); add("target_folder_name_$i") }
    }
    fun allowed(name: String, key: String) = when (name) {
        "lumen_settings" -> key in lumenKeys
        "resource_shelf" -> key in setOf("recent", "subscriptions", "checked", "catalogTime")
        "pan115_local_groups", "pan115_pending_groups" -> key == "groups_v1"
        else -> true
    }
    fun lumen(ctx: Context) = ctx.getSharedPreferences("cloud123_lumen_credentials", 0)
    fun checkSite(values: Map<String, Any?>) {
        val url = values["base_url"] as? String ?: return
        require(url == LumenCredentialStore.loadBaseUrl() || !LumenCredentialStore.hasCredentials()) {
            "光影阁站点与本机登录站点不同，请先退出光影阁或取消还原插件设置"
        }
    }
    fun validate(name: String, key: String, value: Any?) {
        when (name) {
            "lumen_settings" -> require(when (key) {
                "target_folder_count" -> value is Int && value in 1..5
                "transfer_mode" -> value == "single" || value == "dual"
                "base_url" -> value is String && runCatching { val u = URI(value)
                    u.scheme?.lowercase() in listOf("http", "https") && !u.host.isNullOrBlank() && u.userInfo == null && u.query == null && u.fragment == null
                }.getOrDefault(false)
                else -> key in lumenKeys && value is String && (!key.contains("folder_id") || (value.toLongOrNull() ?: -1) >= 0)
            }) { "光影阁设置无效" }
            "resource_shelf" -> if (key == "recent" || key == "subscriptions") {
                require(value is String)
                BackupValidation.depth(value)
                val rows = JSONArray(value)
                require(rows.length() <= if (key == "recent") 80 else BackupStore.MAX_ENTRIES)
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    require(row.optString("owner") in setOf("lumen", "mikan", "hgeme") && (row.opt("id") as? String)?.isNotBlank() == true &&
                        (row.opt("title") as? String)?.isNotBlank() == true && !row.has("payload") && !row.has("link")) { "资源库记录无效" }
                }
            } else require(value is Long || value is Int)
            "plugin_shelves" -> {
                require(value is String && key.isNotBlank())
                BackupValidation.depth(value)
                val lists = JSONObject(value)
                var count = 0
                for (list in lists.keys()) {
                    val rows = lists.getJSONArray(list)
                    count += rows.length()
                    require(count <= BackupStore.MAX_ENTRIES)
                    for (i in 0 until rows.length()) require(rows.optJSONObject(i) != null) { "片单条目无效" }
                }
            }
            "resource_packages" -> require(key.matches(Regex("[a-z][a-z0-9]{1,39}")) && value is String &&
                value.length in 32..22369624) { "插件备份无效" }
            "pan115_local_groups", "pan115_pending_groups" -> {
                require(key == "groups_v1" && value is String)
                BackupValidation.depth(value)
                LegacyGroups.decode(value)
            }
        }
    }
}
