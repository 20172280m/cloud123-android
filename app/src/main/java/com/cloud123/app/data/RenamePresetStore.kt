package com.cloud123.app.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class UserRenamePreset(
    val name: String,
    val rules: List<RenameRule>,
    val createdAt: Long = System.currentTimeMillis(),
    val keepExtension: Boolean = true,
)

@Serializable
data class RenameHistoryItem(
    val id: String,
    val oldName: String,
    val newName: String,
    val parentId: String = "",
)

@Serializable
data class RenameHistoryEntry(
    val at: Long,
    val items: List<RenameHistoryItem>,
)

/** 批量重命名的用户预设与最近执行记录；只存本机，限制条数避免无限增长。 */
object RenamePresetStore {
    private const val PREFS = "cloud123_rename_presets"
    private const val KEY_PRESETS = "presets"
    private const val KEY_HISTORY = "history"
    private const val MAX_PRESETS = 50
    private const val MAX_HISTORY = 20
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun presets(context: Context, account: String = com.cloud123.app.core.AccountStorage.namespace): List<UserRenamePreset> = runCatching { readPresets(context, account) }.getOrDefault(emptyList())

    private fun readPresets(context: Context, account: String): List<UserRenamePreset> {
        val raw = prefs(context, account).getString(KEY_PRESETS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        BackupValidation.validate(PREFS, KEY_PRESETS, raw)
        return json.decodeFromString<List<UserRenamePreset>>(raw)
    }

    fun addPreset(context: Context, name: String, rules: List<RenameRule>, keepExtension: Boolean = true, account: String = com.cloud123.app.core.AccountStorage.namespace): List<UserRenamePreset> {
        val trimmed = name.trim().take(30)
        if (trimmed.isEmpty() || rules.isEmpty()) return readPresets(context, account)
        val next = (listOf(UserRenamePreset(trimmed, rules.map { it.copy(dateParts = it.dateParts.toMutableList()) }, keepExtension = keepExtension)) + readPresets(context, account)
            .filterNot { it.name.equals(trimmed, ignoreCase = true) })
            .take(MAX_PRESETS)
        BackupValidation.validate(PREFS, KEY_PRESETS, json.encodeToString(next))
        check(prefs(context, account).edit().putString(KEY_PRESETS, json.encodeToString(next)).commit()) { "预设保存失败" }
        return next
    }

    fun removePreset(context: Context, name: String, account: String = com.cloud123.app.core.AccountStorage.namespace): List<UserRenamePreset> {
        val next = readPresets(context, account).filterNot { it.name == name }
        BackupValidation.validate(PREFS, KEY_PRESETS, json.encodeToString(next))
        check(prefs(context, account).edit().putString(KEY_PRESETS, json.encodeToString(next)).commit()) { "预设保存失败" }
        return next
    }

    fun history(context: Context, account: String = com.cloud123.app.core.AccountStorage.namespace): List<RenameHistoryEntry> = runCatching { readHistory(context, account) }.getOrDefault(emptyList())

    private fun readHistory(context: Context, account: String): List<RenameHistoryEntry> {
        val raw = prefs(context, account).getString(KEY_HISTORY, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        BackupValidation.validate(PREFS, KEY_HISTORY, raw)
        return json.decodeFromString<List<RenameHistoryEntry>>(raw)
    }

    fun appendHistory(context: Context, items: List<RenameHistoryItem>, account: String = com.cloud123.app.core.AccountStorage.namespace): List<RenameHistoryEntry> {
        if (items.isEmpty()) return history(context, account)
        val next = (listOf(RenameHistoryEntry(beginBatch(context, account), items)) + readHistory(context, account)).take(MAX_HISTORY)
        BackupValidation.validate(PREFS, KEY_HISTORY, json.encodeToString(next))
        check(prefs(context, account).edit().putString(KEY_HISTORY, json.encodeToString(next)).commit()) { "改名记录保存失败" }
        return next
    }

    fun removeHistory(context: Context, at: Long, account: String = com.cloud123.app.core.AccountStorage.namespace): List<RenameHistoryEntry> {
        val next = readHistory(context, account).filterNot { it.at == at }
        BackupValidation.validate(PREFS, KEY_HISTORY, json.encodeToString(next))
        check(prefs(context, account).edit().putString(KEY_HISTORY, json.encodeToString(next)).commit()) { "改名记录保存失败" }
        return next
    }

    fun beginBatch(context: Context, account: String = com.cloud123.app.core.AccountStorage.namespace): Long = maxOf(System.currentTimeMillis(), (readHistory(context, account).maxOfOrNull { it.at } ?: 0) + 1)

    /** 请求前保存一项，最多20批；同批请求逐项追加，取消不丢已发送操作。 */
    fun checkpoint(context: Context, at: Long, item: RenameHistoryItem, account: String = com.cloud123.app.core.AccountStorage.namespace): List<RenameHistoryEntry> {
        val current = readHistory(context, account)
        val previous = current.firstOrNull { it.at == at }
        val old = previous?.items.orEmpty()
        val next = listOf(RenameHistoryEntry(at, old.filterNot { it.id == item.id } + item)) + current.filterNot { it.at == at }
        return saveHistory(context, next.take(MAX_HISTORY), account)
    }

    fun completeRestore(context: Context, at: Long, item: RenameHistoryItem, account: String = com.cloud123.app.core.AccountStorage.namespace): List<RenameHistoryEntry> =
        saveHistory(context, readHistory(context, account).mapNotNull { entry ->
            if (entry.at != at) entry else entry.items.filterNot { it == item }.takeIf { it.isNotEmpty() }?.let { entry.copy(items = it) }
        }, account)

    /** 整页改名记录恢复后回写剩余条目；空列表也写入，避免旧记录复活。 */
    fun saveHistory(context: Context, entries: List<RenameHistoryEntry>, account: String = com.cloud123.app.core.AccountStorage.namespace): List<RenameHistoryEntry> {
        BackupValidation.validate(PREFS, KEY_HISTORY, json.encodeToString(entries))
        check(prefs(context, account).edit().putString(KEY_HISTORY, json.encodeToString(entries)).commit()) { "改名记录保存失败" }
        return entries
    }

    private fun prefs(context: Context, account: String) = com.cloud123.app.core.AccountStorage.preferences(context, PREFS, account)
}
