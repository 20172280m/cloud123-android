package com.cloud123.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class BackupPart(val title: String, val hint: String, vararg val sections: String) {
    PLUGINS("插件安装包", "已签名的插件及版本", "resource_packages"),
    SETTINGS("插件设置与 AVDB", "启用顺序、站源、转存目录、收藏与足迹", "yunhe_resource_modules", "cloud123_resource_sources", "lumen_settings"),
    SHELF("资源库", "订阅、最近浏览和检查时间", "resource_shelf"),
    LISTS("AVDB 片单", "想看、看过和自建片单", "plugin_shelves"),
    GROUPS("115 本地群组", "成员、发送间隔和群发记录", "pan115_local_groups", "pan115_pending_groups"),
    DISPLAY("外观与主页", "主题、布局和各网盘偏好", "appearance", "miuix_ui", "cloud123_display_prefs", "yunhe_storage_home", "cloud_provider_individual_prefs"),
    PLAYER("播放与字幕", "播放器、播放记录、音乐和字幕偏好", "cloud123_player_settings", "cloud123_playback", "cloud123_ai_subtitle", "cloud123_online_subtitle", "cloud123_music", "cloud123_zy"),
    FILES("文件与收藏", "搜索、最近文件、标签、备注、分享和离线目录", "search_history", "local_library", "cloud123_browser", "yunhe_recent_files", "cloud123_offline_target", "yunhe_saved_share_links"),
    MEDIA("媒体库与整理", "媒体条目、整理规则和重命名历史", "cloud123_organize_prefs", "cloud123_organize_records", "cloud123_rename_presets", "cloud123_media_library");

    companion object {
        val all = entries.toSet()
        fun load(ctx: Context): Set<BackupPart> {
            val saved = ctx.getSharedPreferences("backup_scope", 0).getStringSet("parts", null) ?: return all
            return all.filterTo(mutableSetOf()) { it.name in saved }.also { require(it.isNotEmpty()) { "请重新选择备份范围" } }
        }
        fun save(ctx: Context, parts: Set<BackupPart>) {
            require(parts.isNotEmpty())
            ctx.getSharedPreferences("backup_scope", 0).edit().putStringSet("parts", parts.map { it.name }.toSet()).apply()
        }
    }
}

internal fun Set<BackupPart>.sections() = flatMap { it.sections.toList() }.toSet()

internal fun BackupStore.Document.select(parts: Set<BackupPart>): BackupStore.Document {
    require(parts.isNotEmpty()) { "请选择要还原的内容" }
    val names = parts.sections()
    val top = sections.filter { it.name in names && (accountBundles.isEmpty() || it.name in BackupStore.GLOBAL_SECTIONS ||
        it.name in BackupStore.SHARED_AND_SCOPED_SECTIONS) }
    val bundles = accountBundles.mapValues { (_, rows) -> rows.filter { it.name in names } }.filterValues { it.isNotEmpty() }
    require(top.isNotEmpty() || bundles.isNotEmpty()) { "请选择要还原的内容" }
    return copy(sections = top, accountBundles = bundles)
}

internal fun BackupStore.Document.counts(): Map<BackupPart, Int> {
    val rows = sections.filter { accountBundles.isEmpty() || it.name in BackupStore.GLOBAL_SECTIONS || it.name in BackupStore.SHARED_AND_SCOPED_SECTIONS } + accountBundles.values.flatten()
    return BackupPart.entries.mapNotNull { part ->
        val data = rows.filter { it.name in part.sections }
        if (data.isEmpty()) return@mapNotNull null
        part to data.sumOf { section ->
            val values = section.values
            fun items(key: String) = (values[key] as? String)?.let { JSONArray(it).length() } ?: 0
            when (part) {
                BackupPart.GROUPS -> items("groups_v1")
                BackupPart.SHELF -> items("subscriptions") + items("recent")
                BackupPart.LISTS -> values.values.sumOf { JSONObject(it as String).length() }
                else -> values.size
            }
        }
    }.toMap()
}
