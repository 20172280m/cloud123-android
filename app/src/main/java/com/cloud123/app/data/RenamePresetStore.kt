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

/**
 * 批量重命名的用户预设与最近执行记录：
 * - 常用组合（presets）跨云盘通用，123云盘与光鸭云盘共用一套命名组合；
 * - 重命名撤回历史（history）绑定具体云盘 fileId/parentId，仍按账号隔离存储。
 */
object RenamePresetStore {
    private const val PREFS = "cloud123_rename_presets"
    private const val SHARED_PREFS = "cloud123_shared_rename_presets"
    private const val KEY_PRESETS = "presets"
    private const val KEY_HISTORY = "history"
    private const val MAX_PRESETS = 50
    private const val MAX_HISTORY = 20
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun presets(context: Context, account: String = com.cloud123.app.core.AccountStorage.namespace): List<UserRenamePreset> =
        presets(sharedPrefs(context), prefs(context, account))

    internal fun presets(shared: android.content.SharedPreferences, scoped: android.content.SharedPreferences): List<UserRenamePreset> =
        runCatching { readPresets(shared, scoped) }.getOrDefault(emptyList())

    private fun readPresets(shared: android.content.SharedPreferences, scoped: android.content.SharedPreferences): List<UserRenamePreset> {
        ensurePresetsMigrated(shared, scoped)
        val raw = shared.getString(KEY_PRESETS, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        BackupValidation.validate(PREFS, KEY_PRESETS, raw)
        return json.decodeFromString<List<UserRenamePreset>>(raw)
    }

    private fun ensurePresetsMigrated(shared: android.content.SharedPreferences, scoped: android.content.SharedPreferences) {
        if (shared.contains(KEY_PRESETS)) return
        val legacy = scoped.getString(KEY_PRESETS, "").orEmpty()
        if (legacy.isBlank()) return
        val valid = runCatching { BackupValidation.validate(PREFS, KEY_PRESETS, legacy) }.isSuccess
        if (valid) {
            shared.edit().putString(KEY_PRESETS, legacy).commit()
        }
    }

    private fun writePresets(shared: android.content.SharedPreferences, next: List<UserRenamePreset>): List<UserRenamePreset> {
        val encoded = json.encodeToString(next)
        BackupValidation.validate(PREFS, KEY_PRESETS, encoded)
        check(shared.edit().putString(KEY_PRESETS, encoded).commit()) { "预设保存失败" }
        return next
    }

    fun addPreset(
        context: Context,
        name: String,
        rules: List<RenameRule>,
        keepExtension: Boolean = true,
        account: String = com.cloud123.app.core.AccountStorage.namespace,
    ): List<UserRenamePreset> = addPreset(sharedPrefs(context), prefs(context, account), name, rules, keepExtension)

    internal fun addPreset(
        shared: android.content.SharedPreferences,
        scoped: android.content.SharedPreferences,
        name: String,
        rules: List<RenameRule>,
        keepExtension: Boolean = true,
    ): List<UserRenamePreset> {
        val trimmed = name.trim().take(30)
        if (trimmed.isEmpty() || rules.isEmpty()) return readPresets(shared, scoped)
        val next = (listOf(UserRenamePreset(trimmed, rules.map { it.deepCopy() }, keepExtension = keepExtension)) + readPresets(shared, scoped)
            .filterNot { it.name.equals(trimmed, ignoreCase = true) })
            .take(MAX_PRESETS)
        return writePresets(shared, next)
    }

    fun renamePreset(
        context: Context,
        oldName: String,
        newName: String,
        account: String = com.cloud123.app.core.AccountStorage.namespace,
    ): List<UserRenamePreset> = renamePreset(sharedPrefs(context), prefs(context, account), oldName, newName)

    internal fun renamePreset(
        shared: android.content.SharedPreferences,
        scoped: android.content.SharedPreferences,
        oldName: String,
        newName: String,
    ): List<UserRenamePreset> {
        val trimmed = newName.trim().take(30)
        val current = readPresets(shared, scoped)
        if (trimmed.isEmpty()) return current
        require(current.none { it.name.equals(trimmed, ignoreCase = true) && it.name != oldName }) { "已存在同名组合" }
        val next = current.map { if (it.name == oldName) it.copy(name = trimmed) else it }
        return writePresets(shared, next)
    }

    fun removePreset(context: Context, name: String, account: String = com.cloud123.app.core.AccountStorage.namespace): List<UserRenamePreset> =
        removePreset(sharedPrefs(context), prefs(context, account), name)

    internal fun removePreset(
        shared: android.content.SharedPreferences,
        scoped: android.content.SharedPreferences,
        name: String,
    ): List<UserRenamePreset> {
        val next = readPresets(shared, scoped).filterNot { it.name == name }
        return writePresets(shared, next)
    }

    fun history(context: Context, account: String = com.cloud123.app.core.AccountStorage.namespace): List<RenameHistoryEntry> =
        runCatching { readHistory(prefs(context, account)) }.getOrDefault(emptyList())

    internal fun history(scoped: android.content.SharedPreferences): List<RenameHistoryEntry> =
        runCatching { readHistory(scoped) }.getOrDefault(emptyList())

    private fun readHistory(scoped: android.content.SharedPreferences): List<RenameHistoryEntry> {
        val raw = scoped.getString(KEY_HISTORY, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        BackupValidation.validate(PREFS, KEY_HISTORY, raw)
        return json.decodeFromString<List<RenameHistoryEntry>>(raw)
    }

    fun appendHistory(context: Context, items: List<RenameHistoryItem>, account: String = com.cloud123.app.core.AccountStorage.namespace): List<RenameHistoryEntry> =
        appendHistory(prefs(context, account), items)

    internal fun appendHistory(scoped: android.content.SharedPreferences, items: List<RenameHistoryItem>): List<RenameHistoryEntry> {
        if (items.isEmpty()) return history(scoped)
        val next = (listOf(RenameHistoryEntry(beginBatch(scoped), items)) + readHistory(scoped)).take(MAX_HISTORY)
        BackupValidation.validate(PREFS, KEY_HISTORY, json.encodeToString(next))
        check(scoped.edit().putString(KEY_HISTORY, json.encodeToString(next)).commit()) { "改名记录保存失败" }
        return next
    }

    fun removeHistory(context: Context, at: Long, account: String = com.cloud123.app.core.AccountStorage.namespace): List<RenameHistoryEntry> {
        val next = readHistory(prefs(context, account)).filterNot { it.at == at }
        BackupValidation.validate(PREFS, KEY_HISTORY, json.encodeToString(next))
        check(prefs(context, account).edit().putString(KEY_HISTORY, json.encodeToString(next)).commit()) { "改名记录保存失败" }
        return next
    }

    fun beginBatch(context: Context, account: String = com.cloud123.app.core.AccountStorage.namespace): Long =
        beginBatch(prefs(context, account))

    private fun beginBatch(scoped: android.content.SharedPreferences): Long =
        maxOf(System.currentTimeMillis(), (readHistory(scoped).maxOfOrNull { it.at } ?: 0) + 1)

    /** 请求前保存一项，最多20批；同批请求逐项追加，取消不丢已发送操作。 */
    fun checkpoint(context: Context, at: Long, item: RenameHistoryItem, account: String = com.cloud123.app.core.AccountStorage.namespace): List<RenameHistoryEntry> {
        val current = readHistory(prefs(context, account))
        val previous = current.firstOrNull { it.at == at }
        val old = previous?.items.orEmpty()
        val next = listOf(RenameHistoryEntry(at, old.filterNot { it.id == item.id } + item)) + current.filterNot { it.at == at }
        return saveHistory(context, next.take(MAX_HISTORY), account)
    }

    fun completeRestore(context: Context, at: Long, item: RenameHistoryItem, account: String = com.cloud123.app.core.AccountStorage.namespace): List<RenameHistoryEntry> =
        saveHistory(context, readHistory(prefs(context, account)).mapNotNull { entry ->
            if (entry.at != at) entry else entry.items.filterNot { it == item }.takeIf { it.isNotEmpty() }?.let { entry.copy(items = it) }
        }, account)

    /** 整页改名记录恢复后回写剩余条目；空列表也写入，避免旧记录复活。 */
    fun saveHistory(context: Context, entries: List<RenameHistoryEntry>, account: String = com.cloud123.app.core.AccountStorage.namespace): List<RenameHistoryEntry> {
        BackupValidation.validate(PREFS, KEY_HISTORY, json.encodeToString(entries))
        check(prefs(context, account).edit().putString(KEY_HISTORY, json.encodeToString(entries)).commit()) { "改名记录保存失败" }
        return entries
    }

    internal fun snapshot(context: Context, account: String, scopedOnly: Boolean = false): Map<String, Any?> =
        snapshot(sharedPrefs(context), prefs(context, account), scopedOnly)

    internal fun snapshot(
        shared: android.content.SharedPreferences,
        scoped: android.content.SharedPreferences,
        scopedOnly: Boolean = false,
    ): Map<String, Any?> {
        ensurePresetsMigrated(shared, scoped)
        val merged = linkedMapOf<String, Any?>()
        val historyRaw = scoped.all[KEY_HISTORY]
        if (historyRaw != null) merged[KEY_HISTORY] = historyRaw
        if (!scopedOnly) {
            val presetsRaw = shared.all[KEY_PRESETS]
            if (presetsRaw != null) merged[KEY_PRESETS] = presetsRaw
        }
        return merged
    }

    internal fun restoreBackup(context: Context, values: Map<String, Any?>, account: String, scopedOnly: Boolean = false) =
        restoreBackup(sharedPrefs(context), prefs(context, account), values, scopedOnly)

    internal fun restoreBackup(
        shared: android.content.SharedPreferences,
        scoped: android.content.SharedPreferences,
        values: Map<String, Any?>,
        scopedOnly: Boolean = false,
    ) {
        val scopedEditor = scoped.edit().clear()
        val history = values[KEY_HISTORY] as? String
        if (history != null) scopedEditor.putString(KEY_HISTORY, history)
        check(scopedEditor.commit()) { "写入 $PREFS 失败，请检查可用空间" }

        if (!scopedOnly) {
            val sharedEditor = shared.edit().clear()
            val presets = values[KEY_PRESETS] as? String
            if (presets != null) sharedEditor.putString(KEY_PRESETS, presets)
            check(sharedEditor.commit()) { "写入共享重命名预设失败，请检查可用空间" }
        }
    }

    private fun sharedPrefs(context: Context) =
        context.applicationContext.getSharedPreferences(SHARED_PREFS, Context.MODE_PRIVATE)

    private fun prefs(context: Context, account: String) =
        com.cloud123.app.core.AccountStorage.preferences(context, PREFS, account)
}
