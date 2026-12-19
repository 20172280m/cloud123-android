package com.cloud123.app.data

import android.content.Context
import com.cloud123.app.core.AppearanceStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import android.util.AtomicFile

/** 本机数据备份：白名单 SharedPreferences 整库导出为普通 JSON，导入时整份覆盖。 */
object BackupStore {
    // 严格白名单：永不导出登录 token、设备身份或上传凭据。
    val SECTIONS = listOf(
        "appearance", "search_history", "local_library", "cloud123_display_prefs",
        "cloud123_player_settings", "cloud123_playback", "cloud123_organize_prefs",
        "cloud123_organize_records", "cloud123_rename_presets", "cloud123_browser",
        "cloud123_media_library",
    )
    private val LEGACY_SECTIONS = SECTIONS + "cloud123_downloads"
    const val MAX_BACKUP_BYTES = 32 * 1024 * 1024
    const val MAX_ENTRIES = 20_000
    const val MAX_KEY_LENGTH = 512

    /** 先按当前设置结构检查已知键，避免合法JSON写成错误类型后在设置页崩溃。 */
    private fun validateValue(name: String, key: String, value: Any?) {
        require(key.length <= MAX_KEY_LENGTH) { "备份字段名过长" }
        require(value == null || value is String || value is Boolean || value is Int || value is Long || value is Float || value is Double || value is Set<*> && value.all { it is String }) { "不支持的备份字段类型：$name/$key" }
        if (value is Number) require(value.toDouble().isFinite()) { "备份包含无效数字" }
        BackupValidation.validate(name, key, value)
        if (name == "appearance" && key == "theme_mode" && value != null) require(value in listOf("SYSTEM", "LIGHT", "DARK")) { "外观设置无效" }
        if (name == "cloud123_browser" && key == "tiled" && value != null) require(value is Boolean) { "浏览显示方式类型无效" }
    }

    data class Section(
        val name: String, val values: Map<String, Any?>,
        val merge: Boolean = false,
        /** 鸿蒙本地库分区按子集合替换；未提供的收藏/标签/备注保持不变。 */
        val jsonFields: Set<String> = emptySet(),
    )

    data class Document(
        val createdAt: Long, val sections: List<Section>, val source: String = "Android",
        val converted: List<String> = emptyList(), val warnings: List<String> = emptyList(),
    ) {
        val totalEntries: Int get() = sections.sumOf { it.values.size }
    }

    fun export(context: Context, account: String = com.cloud123.app.core.AccountStorage.namespace): String = synchronized(MediaLibraryStore.FILE_LOCK) {
        val root = JSONObject()
        root.put("schema", 2)
        root.put("createdAt", System.currentTimeMillis())
        val sections = JSONObject()
        val types = JSONObject()
        var total = 0
        for (name in SECTIONS) {
            val all = snapshot(context, name, account).toMutableMap()
            if (name == "cloud123_organize_prefs" && all.containsKey("recognition_word_rules") && !all.containsKey("recognition_word_mode")) all["recognition_word_mode"] = com.cloud123.app.core.RecognitionWords.LITERAL
            if (name == "cloud123_media_library" && !all.containsKey("library_items")) all["library_items"] = "[]"
            if (all.isEmpty()) continue
            val obj = JSONObject()
            val sectionTypes = JSONObject()
            for ((key, original) in all) {
                val value = BackupValidation.portable(name, key, original)
                validateValue(name, key, value)
                sectionTypes.put(key, when (value) {
                    is Int -> "int"; is Long -> "long"; is Float, is Double -> "float"
                    is Boolean -> "boolean"; is Set<*> -> "set"; else -> "string"
                })
                when (value) {
                    is String, is Boolean, is Int, is Long, is Float, is Double -> obj.put(key, value)
                    is Set<*> -> obj.put(key, JSONArray(value.map { it.toString() }))
                    else -> obj.put(key, value.toString())
                }
            }
            sections.put(name, obj)
            types.put(name, sectionTypes)
            total += all.size
            require(total <= MAX_ENTRIES) { "备份条目超过上限" }
        }
        if (total == 0) throw IllegalStateException("本机暂无可备份的数据")
        root.put("sections", sections)
        root.put("types", types)
        val output = root.toString(2)
        require(output.toByteArray(Charsets.UTF_8).size <= MAX_BACKUP_BYTES) { "备份数据超过 32 MB 上限" }
        output
    }

    fun parse(text: String): Document {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BACKUP_BYTES) { "备份文件超过 32 MB 上限" }
        BackupValidation.depth(text)
        val root = runCatching { JSONObject(text.removePrefix("\uFEFF")) }.getOrElse { throw IllegalArgumentException("备份文件不是有效的 JSON") }
        if (root.has("app")) return HarmonyBackup.parse(root).also { doc ->
            doc.sections.forEach { section -> section.values.forEach { (key, value) -> validateValue(section.name, key, value) } }
        }
        require(root.opt("schema") is Int && root.getInt("schema") in 1..2) { "备份文件版本不受支持" }
        val createdAt = root.optLong("createdAt", 0L)
        val sectionsObj = root.optJSONObject("sections") ?: throw IllegalArgumentException("备份文件缺少 sections")
        val sections = mutableListOf<Section>()
        for (name in LEGACY_SECTIONS) {
            // 系统 DownloadManager 的任务 ID 仅在当前设备有效，不应在另一设备恢复。
            if (name == "cloud123_downloads") continue
            if (!sectionsObj.has(name)) continue
            val obj = sectionsObj.get(name) as? JSONObject ?: throw IllegalArgumentException("备份分区必须是对象：$name")
            val types = root.optJSONObject("types")?.optJSONObject(name)
            val values = linkedMapOf<String, Any?>()
            for (key in obj.keys()) {
                require(key.length <= MAX_KEY_LENGTH) { "备份字段名过长" }
                val value = obj.opt(key)
                val type = types?.optString(key).orEmpty()
                require(type in setOf("", "long", "int", "float", "string", "boolean", "set")) { "未知备份类型：$key" }
                require(value == JSONObject.NULL || when (type) {
                    "long", "int", "float" -> value is Number
                    "string" -> value is String
                    "boolean" -> value is Boolean
                    "set" -> value is JSONArray
                    else -> true
                }) { "备份类型标记与数据不符：$key" }
                values[key] = when {
                    type == "long" && value is Number -> {
                        require(value is Int || value is Long) { "备份长整数类型无效：$key" }
                        value.toLong()
                    }
                    type == "int" && value is Number -> {
                        require(value.toDouble() in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble() && value.toDouble() == value.toLong().toDouble()) { "备份整数越界：$key" }
                        value.toInt()
                    }
                    type == "float" && value is Number -> value.toFloat().also { require(it.isFinite()) { "备份浮点数越界：$key" } }
                    else -> when (value) {
                    is JSONArray -> (0 until value.length()).map { index ->
                        require(value.get(index) is String) { "备份集合必须是字符串：$key" }
                        value.getString(index)
                    }.toSet()
                    JSONObject.NULL -> null
                    is String, is Boolean, is Int, is Long, is Float, is Double -> value
                    else -> throw IllegalArgumentException("备份字段类型不受支持：$name/$key")
                    }
                }
            }
            values.keys.toList().forEach { key ->
                validateValue(name, key, values[key])
                values[key] = if (name == "cloud123_media_library" && key == "last_scan_at" && values[key] is Number) (values[key] as Number).toLong()
                    else BackupValidation.portable(name, key, values[key])
            }
            if (name == "cloud123_organize_prefs" && values["recognition_word_rules"] is String) {
                values.putIfAbsent("recognition_word_mode", com.cloud123.app.core.RecognitionWords.LITERAL)
                com.cloud123.app.core.RecognitionWords.validate((values.getValue("recognition_word_rules") as String).lines(), values.getValue("recognition_word_mode") as String)
            }
            sections += Section(name, values)
            require(sections.sumOf { it.values.size } <= MAX_ENTRIES) { "备份条目超过 20000 项上限" }
        }
        if (sections.isEmpty()) throw IllegalArgumentException("备份文件没有可还原的数据")
        return Document(createdAt, sections)
    }

    fun apply(context: Context, document: Document, account: String = com.cloud123.app.core.AccountStorage.namespace) = synchronized(MediaLibraryStore.FILE_LOCK) {
        require(document.sections.all { it.name in SECTIONS }) { "备份包含不允许还原的数据" }
        require(document.sections.map { it.name }.distinct().size == document.sections.size) { "备份存在重复数据分区" }
        require(document.totalEntries <= MAX_ENTRIES) { "备份条目超过上限" }
        document.sections.forEach { section -> section.values.forEach { (key,value) -> validateValue(section.name,key,value) } }
        // 先比较已存在设置的实际存储类型，禁止 Float/Boolean 等被错误类型覆盖。
        document.sections.forEach { section ->
            val current = snapshot(context, section.name, account)
            section.values.forEach { (key,value) ->
                val old = current[key]
                if (old != null && value != null) {
                    val compatible = old is String && value is String || old is Boolean && value is Boolean ||
                        old is Int && value is Int || old is Long && value is Long || old is Float && (value is Float || value is Double) ||
                        old is Set<*> && value is Set<*>
                    require(compatible) { "备份字段类型与当前设置不符：${section.name}/$key" }
                }
            }
        }
        val values = document.sections.associate { section ->
            section.name to materialize(section, snapshot(context, section.name, account)).mapValues { (key, value) ->
                validateValue(section.name, key, value)
                BackupValidation.portable(section.name, key, value)
            }
        }
        val names = document.sections.map { it.name }
        try {
            RestoreTransaction.apply(names, { name ->
                snapshot(context, name, account).toMutableMap().also { before ->
                    if (name == "cloud123_media_library" && values.getValue(name).containsKey("library_items") && !before.containsKey("library_items")) before["library_items"] = null
                }
            }, { name, data -> writeSection(context,name,data,account) }, values)
        } catch (error: Exception) {
            reload(context,account)
            if (error.suppressed.isNotEmpty()) throw IllegalStateException("还原失败，且部分旧数据未能回滚，请保留备份文件并重新导入",error)
            throw IllegalStateException("还原失败，已回滚旧数据：${error.message}",error)
        }
        reload(context,account)
    }

    /** 纯数据合并，便于验证只导入备注不会清空收藏或标签。 */
    internal fun materialize(section: Section, current: Map<String, *>): Map<String, Any?> {
        val target = linkedMapOf<String, Any?>()
        if (section.merge) current.forEach { (key, value) -> target[key] = value }
        target.putAll(section.values)
        if (section.name == "cloud123_organize_prefs") {
            if (section.values.containsKey("recognition_word_rules") && !section.values.containsKey("recognition_word_mode")) {
                target["recognition_word_mode"] = com.cloud123.app.core.RecognitionWords.LITERAL
            }
            val mode = target["recognition_word_mode"] as? String ?: com.cloud123.app.core.RecognitionWords.LITERAL
            val rules = target["recognition_word_rules"] as? String
            if (rules != null) com.cloud123.app.core.RecognitionWords.validate(rules.lines(), mode)
        }
        if (section.jsonFields.isNotEmpty()) {
            require(section.merge && section.name == "local_library" && section.jsonFields.all { it in setOf("favoriteGroups", "favorites", "tags", "tagged", "notes") }) { "不支持的分区合并" }
            val old = current["data"]
            require(old == null || old is String) { "原有本地库类型损坏" }
            if (old is String) BackupValidation.depth(old)
            val merged = if (old == null) JSONObject() else JSONObject(old as String)
            val incoming = JSONObject(section.values["data"] as String)
            section.jsonFields.forEach { merged.put(it, incoming.get(it)) }
            target["data"] = merged.toString()
        }
        return target
    }

    /** library_items 是备份专用虚拟键，真正数据仍在独立 JSON 文件。 */
    private fun snapshot(context: Context, name: String, account: String): Map<String, Any?> {
        if (name == "cloud123_organize_prefs") return com.cloud123.app.core.OrganizePrefs.snapshot(context, account)
        if (name == "cloud123_rename_presets") return RenamePresetStore.snapshot(context, account)
        val data = com.cloud123.app.core.AccountStorage.preferences(context, name, account).all.mapValues { (_, value) -> if (value is Set<*>) value.toSet() else value }.toMutableMap()
        if (name == "cloud123_media_library") {
            val file = com.cloud123.app.core.AccountStorage.mediaLibraryFile(context,account)
            val atomic = AtomicFile(file)
            if (file.exists() || File(file.path + ".bak").exists()) {
                data["library_items"] = atomic.openRead().use { BoundedInput.read(it, MAX_BACKUP_BYTES.toLong()).toString(Charsets.UTF_8) }
            }
        }
        return data
    }

    private fun writeSection(context: Context, name: String, values: Map<String, Any?>, account: String) {
        if (name == "cloud123_organize_prefs") {
            com.cloud123.app.core.OrganizePrefs.restoreBackup(context, values, account)
            return
        }
        if (name == "cloud123_rename_presets") {
            RenamePresetStore.restoreBackup(context, values, account)
            return
        }
        if (name == "cloud123_media_library" && values.containsKey("library_items")) {
            val atomic = AtomicFile(com.cloud123.app.core.AccountStorage.mediaLibraryFile(context,account))
            val text = values["library_items"] as? String
            if (text == null) atomic.delete() else {
                val stream = atomic.startWrite()
                try { stream.write(text.toByteArray(Charsets.UTF_8)); atomic.finishWrite(stream) }
                catch (error: Exception) { atomic.failWrite(stream); throw error }
            }
            MediaLibraryStore.externalWrite()
        }
        val editor = com.cloud123.app.core.AccountStorage.preferences(context, name, account).edit().clear()
        for ((key,value) in values.filterKeys { name != "cloud123_media_library" || it != "library_items" }) when (value) {
            null -> editor.remove(key)
            is String -> editor.putString(key,value)
            is Boolean -> editor.putBoolean(key,value)
            is Int -> editor.putInt(key,value)
            is Long -> editor.putLong(key,value)
            is Float -> editor.putFloat(key,value)
            is Double -> editor.putFloat(key,value.toFloat())
            is Set<*> -> editor.putStringSet(key,value.map { it as String }.toSet())
            else -> error("不允许的备份数据类型")
        }
        check(editor.commit()) { "写入 $name 失败，请检查可用空间" }
    }
    private fun reload(context: Context, account: String) {
        if (com.cloud123.app.core.AccountStorage.namespace != account) return
        AppearanceStore.init(context)
        LocalLibraryStore.init(context)
        com.cloud123.app.core.DisplayPrefs.notifyHomeNavChanged()
    }
}
