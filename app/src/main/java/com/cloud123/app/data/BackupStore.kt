package com.cloud123.app.data

import android.content.Context
import com.cloud123.app.ui.resource.ResourcePluginStore
import com.cloud123.app.data.pan115.LegacyGroups
import com.cloud123.app.core.AccountStorage
import com.cloud123.app.core.AiSubtitlePrefs
import com.cloud123.app.core.AppearanceStore
import com.cloud123.app.core.OnlineSubtitlePrefs
import com.cloud123.app.core.ResourceSourcePrefs
import com.cloud123.app.ui.theme.MiuixAppearance
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import android.util.AtomicFile

/** 本机数据备份：白名单 SharedPreferences 导出为 JSON，兼容旧版单账号及新版多网盘多账号全量备份。 */
object BackupStore {
    // 全局共享偏好（跨所有网盘与账号共用）。
    val GLOBAL_SECTIONS = listOf(
        "appearance", "miuix_ui", "cloud123_display_prefs", "cloud123_player_settings",
        "cloud123_ai_subtitle", "cloud123_online_subtitle", "cloud123_resource_sources",
        "yunhe_resource_modules", "yunhe_storage_home", "cloud_provider_individual_prefs",
        "yunhe_recent_files", "cloud123_offline_target", "pan115_pending_groups",
        "resource_shelf", "plugin_shelves", "resource_packages", "lumen_settings",
    )
    // 随账号分区隔离的数据（123 / 光鸭 / 115 / 百度 / PikPak / 夸克各自独立）。
    val ACCOUNT_SECTIONS = listOf(
        "search_history", "local_library", "cloud123_playback", "cloud123_organize_prefs",
        "cloud123_organize_records", "cloud123_rename_presets", "cloud123_browser",
        "cloud123_media_library", "cloud123_music", "cloud123_zy", "yunhe_saved_share_links", "pan115_local_groups",
    )
    // 严格白名单：永不导出登录 token、Cookie、WebDAV 密码、设备身份、API Key 或上传会话。
    val SECTIONS = (GLOBAL_SECTIONS + ACCOUNT_SECTIONS).distinct()
    private val LEGACY_SECTIONS = SECTIONS + "cloud123_downloads"
    // 部分包含敏感项或临时缓存的分区：导出与解析均剔除这些键，还原时保留本机原有值。
    internal val PRESERVED_LOCAL_KEYS: Map<String, Set<String>> = mapOf(
        "cloud123_ai_subtitle" to setOf("api_key"),
        "cloud123_online_subtitle" to setOf("assrt_api_token", "subhd_cookie"),
        "cloud123_resource_sources" to setOf("site_verification_json", "ext_title_cache_json"),
    )
    internal val SHARED_AND_SCOPED_SECTIONS = setOf("cloud123_organize_prefs", "cloud123_rename_presets")
    const val CURRENT_SCHEMA = 4
    const val MAX_BACKUP_BYTES = 32 * 1024 * 1024
    const val MAX_ENTRIES = 20_000
    const val MAX_KEY_LENGTH = 512

    /** 先按当前设置结构检查已知键，避免合法JSON写成错误类型后在设置页崩溃。 */
    private fun validateValue(name: String, key: String, value: Any?) {
        require(key.length <= MAX_KEY_LENGTH) { "备份字段名过长" }
        require(value == null || value is String || value is Boolean || value is Int || value is Long || value is Float || value is Double || value is Set<*> && value.all { it is String }) { "不支持的备份字段类型：$name/$key" }
        if (value is Number) require(value.toDouble().isFinite()) { "备份包含无效数字" }
        PortablePluginData.validate(name, key, value)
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
        val createdAt: Long,
        val sections: List<Section>,
        val source: String = "Android",
        val converted: List<String> = emptyList(),
        val warnings: List<String> = emptyList(),
        val accountBundles: Map<String, List<Section>> = emptyMap(),
    ) {
        val totalEntries: Int get() = sections.sumOf { it.values.size }
        val accountCount: Int get() = accountBundles.size
        val summaryLabel: String
            get() = if (accountBundles.isNotEmpty()) {
                "${accountBundles.size} 个账号分区，共 ${totalEntries + accountBundles.values.flatten().sumOf { it.values.size }} 项"
            } else {
                "$totalEntries 项本机设置"
            }
    }

    private fun serializeSections(
        sectionNames: List<String>,
        snapshotLoader: (String) -> Map<String, Any?>,
    ): Triple<JSONObject, JSONObject, Int> {
        val sectionsObj = JSONObject()
        val typesObj = JSONObject()
        var count = 0
        for (name in sectionNames) {
            val excluded = PRESERVED_LOCAL_KEYS[name].orEmpty()
            val all = snapshotLoader(name).filterKeys { it !in excluded }.toMutableMap()
            if (name == "cloud123_organize_prefs" && all.containsKey("recognition_word_rules") && !all.containsKey("recognition_word_mode")) {
                all["recognition_word_mode"] = com.cloud123.app.core.RecognitionWords.LITERAL
            }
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
            sectionsObj.put(name, obj)
            typesObj.put(name, sectionTypes)
            count += all.size
        }
        return Triple(sectionsObj, typesObj, count)
    }

    /** 预览只读配置和包名，不需要编码插件，也不会因超出导出上限而无法取消选择。 */
    internal fun preview(context: Context, account: String) = synchronized(MediaLibraryStore.FILE_LOCK) {
        fun row(name: String, ns: String, bundle: Boolean) : Section? {
            val data = if (name == "resource_packages") ResourcePluginStore.packageNames(context).associateWith { true }
                else snapshot(context, name, ns, bundle && name in SHARED_AND_SCOPED_SECTIONS)
            val safe = data.filterKeys { it !in PRESERVED_LOCAL_KEYS[name].orEmpty() }
            return if (safe.isEmpty()) null else Section(name, safe)
        }
        val accounts = (AccountStorage.readyAccounts(context) + account).distinct().filter { it.matches(AccountStorage.NAMESPACE_HEX) }
        val top = (if (accounts.isEmpty()) SECTIONS - "pan115_local_groups" else GLOBAL_SECTIONS + SHARED_AND_SCOPED_SECTIONS)
            .mapNotNull { row(it, account, false) }
        val scoped = accounts.associateWith { ns -> ACCOUNT_SECTIONS.mapNotNull { row(it, ns, true) } }.filterValues { it.isNotEmpty() }
        Document(0L, top, accountBundles = scoped).counts()
    }

    fun export(
        context: Context,
        account: String = AccountStorage.namespace,
        includeAllAccounts: Boolean = true,
        parts: Set<BackupPart> = BackupPart.load(context),
    ): String = synchronized(MediaLibraryStore.FILE_LOCK) {
        val names = parts.sections()
        val root = JSONObject()
        root.put("schema", CURRENT_SCHEMA)
        // 注意：勿使用 "app" 作为根字段，旧解析器用 root.has("app") 识别鸿蒙备份。
        root.put("format", "yunhe-android")
        root.put("createdAt", System.currentTimeMillis())

        val top = if ((includeAllAccounts || "pan115_local_groups" in names) && account.matches(AccountStorage.NAMESPACE_HEX)) GLOBAL_SECTIONS + SHARED_AND_SCOPED_SECTIONS
            else SECTIONS - "pan115_local_groups"
        val (sections, types, topCount) = serializeSections(top.filter { it in names }) { name ->
            snapshot(context, name, account, scopedOnly = false)
        }
        var total = topCount
        require(total <= MAX_ENTRIES) { "备份条目超过上限" }

        val accountsObj = JSONObject()
        if (includeAllAccounts || "pan115_local_groups" in names) {
            val targets = ((if (includeAllAccounts) AccountStorage.readyAccounts(context) else emptyList()) + account)
                .filter { it.matches(AccountStorage.NAMESPACE_HEX) }
                .distinct()
            for (ns in targets) {
                val (accSections, accTypes, accCount) = serializeSections(ACCOUNT_SECTIONS.filter { it in names }) { name ->
                    snapshot(context, name, ns, scopedOnly = name in SHARED_AND_SCOPED_SECTIONS)
                }
                if (accCount == 0) continue
                total += accCount
                require(total <= MAX_ENTRIES) { "备份条目超过 20000 项上限" }
                accountsObj.put(
                    ns,
                    JSONObject()
                        .put("sections", accSections)
                        .put("types", accTypes),
                )
            }
        }
        if (topCount == 0 && accountsObj.length() == 0) throw IllegalStateException("所选范围暂无可备份的数据")
        root.put("sections", sections)
        root.put("types", types)
        if (accountsObj.length() > 0) root.put("accounts", accountsObj)
        val output = root.toString(2)
        require(output.toByteArray(Charsets.UTF_8).size <= MAX_BACKUP_BYTES) { "备份数据超过 32 MB 上限" }
        output
    }

    private fun parseSectionMap(
        sectionsObj: JSONObject,
        typesRoot: JSONObject?,
        allowedNames: List<String>,
    ): List<Section> {
        val sections = mutableListOf<Section>()
        for (name in allowedNames) {
            // 系统 DownloadManager 的任务 ID 仅在当前设备有效，不应在另一设备恢复。
            if (name == "cloud123_downloads") continue
            if (!sectionsObj.has(name)) continue
            val obj = sectionsObj.get(name) as? JSONObject ?: throw IllegalArgumentException("备份分区必须是对象：$name")
            val types = typesRoot?.optJSONObject(name)
            val excluded = PRESERVED_LOCAL_KEYS[name].orEmpty()
            val values = linkedMapOf<String, Any?>()
            for (key in obj.keys()) {
                require(key.length <= MAX_KEY_LENGTH) { "备份字段名过长" }
                if (key in excluded || !PortablePluginData.allowed(name, key)) continue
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
                values[key] = if (((name == "cloud123_media_library" && key == "last_scan_at") || (name == "resource_shelf" && key in setOf("checked", "catalogTime"))) && values[key] is Number) (values[key] as Number).toLong()
                else BackupValidation.portable(name, key, values[key])
            }
            if (name == "cloud123_organize_prefs" && values["recognition_word_rules"] is String) {
                values.putIfAbsent("recognition_word_mode", com.cloud123.app.core.RecognitionWords.LITERAL)
                com.cloud123.app.core.RecognitionWords.validate((values.getValue("recognition_word_rules") as String).lines(), values.getValue("recognition_word_mode") as String)
            }
            if (values.isNotEmpty() || name == "local_library") {
                sections += Section(name, values)
            }
            require(sections.sumOf { it.values.size } <= MAX_ENTRIES) { "备份条目超过 20000 项上限" }
        }
        return sections
    }

    fun parse(text: String): Document {
        require(text.toByteArray(Charsets.UTF_8).size <= MAX_BACKUP_BYTES) { "备份文件超过 32 MB 上限" }
        BackupValidation.depth(text)
        val root = runCatching { JSONObject(text.removePrefix("\uFEFF")) }.getOrElse { throw IllegalArgumentException("备份文件不是有效的 JSON") }
        if (root.has("app")) return HarmonyBackup.parse(root).also { doc ->
            doc.sections.forEach { section -> section.values.forEach { (key, value) -> validateValue(section.name, key, value) } }
        }
        require(root.opt("schema") is Int && root.getInt("schema") in 1..CURRENT_SCHEMA) { "备份文件版本不受支持" }
        val createdAt = root.optLong("createdAt", 0L)
        val sectionsObj = root.optJSONObject("sections") ?: throw IllegalArgumentException("备份文件缺少 sections")
        // 历史版本的群组位于顶层，无法推断其所属的 115 账号。
        val sections = parseSectionMap(sectionsObj, root.optJSONObject("types"), LEGACY_SECTIONS).map {
            if (it.name == "pan115_local_groups") it.copy(name = "pan115_pending_groups") else it
        }
        val accountBundles = linkedMapOf<String, List<Section>>()
        val accountsObj = root.optJSONObject("accounts")
        var totalEntries = sections.sumOf { it.values.size }
        if (accountsObj != null) {
            for (ns in accountsObj.keys()) {
                require(ns.matches(AccountStorage.NAMESPACE_HEX)) { "备份包含无效的账号分区标识" }
                val bundleObj = accountsObj.get(ns) as? JSONObject ?: throw IllegalArgumentException("账号分区必须是对象")
                val accSectionsObj = bundleObj.optJSONObject("sections") ?: continue
                val accSections = parseSectionMap(accSectionsObj, bundleObj.optJSONObject("types"), ACCOUNT_SECTIONS)
                if (accSections.isNotEmpty()) {
                    totalEntries += accSections.sumOf { it.values.size }
                    require(totalEntries <= MAX_ENTRIES) { "备份条目超过 20000 项上限" }
                    accountBundles[ns] = accSections
                }
            }
        }
        if (sections.isEmpty() && accountBundles.isEmpty()) throw IllegalArgumentException("备份文件没有可还原的数据")
        return Document(
            createdAt = createdAt,
            sections = sections,
            source = if (root.getInt("schema") >= 3) "云合 Android（多账号）" else "Android",
            warnings = if (sections.any { it.name == "pan115_pending_groups" }) listOf("旧群组将在 115 老乡页确认归属后合并。") else emptyList(),
            accountBundles = accountBundles,
        )
    }

    private fun checkTypeCompatibility(
        context: Context,
        sections: List<Section>,
        account: String,
        scopedOnly: Boolean,
    ) {
        sections.forEach { section ->
            val current = snapshot(context, section.name, account, scopedOnly = scopedOnly && section.name in SHARED_AND_SCOPED_SECTIONS)
            section.values.forEach { (key, value) ->
                val old = current[key]
                if (old != null && value != null) {
                    val compatible = old is String && value is String || old is Boolean && value is Boolean ||
                        old is Int && value is Int || old is Long && value is Long || old is Float && (value is Float || value is Double) ||
                        old is Set<*> && value is Set<*>
                    require(compatible) { "备份字段类型与当前设置不符：${section.name}/$key" }
                }
            }
        }
    }

    fun apply(context: Context, document: Document, account: String = AccountStorage.namespace) = synchronized(MediaLibraryStore.FILE_LOCK) {
        require(document.sections.all { it.name in SECTIONS && it.name != "pan115_local_groups" }) { "备份包含不允许还原的数据" }
        require(document.sections.map { it.name }.distinct().size == document.sections.size) { "备份存在重复数据分区" }
        val allEntries = document.totalEntries + document.accountBundles.values.sumOf { list -> list.sumOf { it.values.size } }
        require(allEntries <= MAX_ENTRIES) { "备份条目超过上限" }
        document.sections.forEach { section -> section.values.forEach { (key, value) -> validateValue(section.name, key, value) } }
        document.accountBundles.forEach { (ns, list) ->
            require(ns.matches(AccountStorage.NAMESPACE_HEX)) { "备份包含无效账号分区" }
            require(list.all { it.name in ACCOUNT_SECTIONS }) { "账号分区包含不允许还原的数据" }
            require(list.map { it.name }.distinct().size == list.size) { "账号分区存在重复数据" }
            list.forEach { section -> section.values.forEach { (key, value) -> validateValue(section.name, key, value) } }
        }

        // schema=3 且含多账号包时：顶层仅还原全局配置（含共享整理规则/重命名预设），各账号独立分区严格按原命名空间回写，避免串号污染。
        val topLevelSections = if (document.accountBundles.isNotEmpty()) {
            document.sections.filter { section ->
                section.name in GLOBAL_SECTIONS || section.name in SHARED_AND_SCOPED_SECTIONS
            }.map { section ->
                if (section.name == "cloud123_organize_prefs") {
                    section.copy(values = section.values.filterKeys { it !in setOf("library_root_id", "library_root_name") })
                } else if (section.name == "cloud123_rename_presets") {
                    section.copy(values = section.values.filterKeys { it != "history" })
                } else section
            }.filter { it.values.isNotEmpty() }
        } else {
            document.sections
        }

        val packages = topLevelSections.singleOrNull { it.name == "resource_packages" }?.values.orEmpty()
        val preferences = topLevelSections.filterNot { it.name == "resource_packages" }
        preferences.firstOrNull { it.name == "lumen_settings" }?.let { PortablePluginData.checkSite(it.values) }
        checkTypeCompatibility(context, preferences, account, scopedOnly = false)
        document.accountBundles.forEach { (ns, list) ->
            checkTypeCompatibility(context, list, ns, scopedOnly = true)
        }

        val topValues = preferences.associate { section ->
            val current = snapshot(context, section.name, account, scopedOnly = false)
            val isSharedOnly = document.accountBundles.isNotEmpty() && section.name in SHARED_AND_SCOPED_SECTIONS
            val materialized = if (isSharedOnly) {
                val merged = current.toMutableMap()
                if (section.name == "cloud123_organize_prefs") {
                    merged.keys.removeAll { it !in setOf("library_root_id", "library_root_name") }
                } else if (section.name == "cloud123_rename_presets") {
                    merged.remove("presets")
                }
                merged.putAll(section.values)
                merged
            } else {
                materialize(section, current)
            }
            section.name to materialized.mapValues { (key, value) ->
                validateValue(section.name, key, value)
                BackupValidation.portable(section.name, key, value)
            }
        }
        // 让全局、所有账号及插件共用一次回滚边界，避免后一个账号失败时前一个已被覆盖。
        val targets = linkedMapOf<String, Pair<String?, String>>()
        val changes = linkedMapOf<String, Map<String, Any?>>()
        for ((name, data) in topValues) {
            targets[name] = null to name
            changes[name] = data
        }
        for ((ns, sections) in document.accountBundles) {
            for (section in sections) {
                val id = ns + ":" + section.name
                targets[id] = ns to section.name
                changes[id] = materialize(section, snapshot(context, section.name, ns, true)).mapValues { (key, value) ->
                    validateValue(section.name, key, value)
                    BackupValidation.portable(section.name, key, value)
                }
            }
        }
        try {
            ResourcePluginStore.withRestoredPackages(context, packages) {
                RestoreTransaction.apply(changes.keys.toList(), { id ->
                    val (ns, name) = targets.getValue(id)
                    snapshot(context, name, ns ?: account, ns != null).toMutableMap().also { before ->
                        if (name == "cloud123_media_library" && !before.containsKey("library_items")) before["library_items"] = null
                    }.toMap()
                }, { id, data ->
                    val (ns, name) = targets.getValue(id)
                    writeSection(context, name, data, ns ?: account, ns != null)
                }, changes)
            }
        } catch (error: Exception) {
            reload(context, account)
            if (error.suppressed.isNotEmpty()) throw IllegalStateException("还原失败，且部分旧数据未能回滚，请保留备份文件并重新导入", error)
            throw IllegalStateException("还原失败，已回滚旧数据：${error.message}", error)
        }
        document.accountBundles.keys.forEach { AccountStorage.markAccountReady(context, it) }
        reload(context, account)
    }

    /** 纯数据合并，便于验证只导入备注不会清空收藏或标签。 */
    internal fun materialize(section: Section, current: Map<String, *>): Map<String, Any?> {
        if (section.name == "pan115_pending_groups") {
            return mapOf("groups_v1" to LegacyGroups.merge(current["groups_v1"] as? String, section.values.getValue("groups_v1") as String))
        }
        val target = linkedMapOf<String, Any?>()
        val preserved = PRESERVED_LOCAL_KEYS[section.name].orEmpty()
        if (section.merge) current.forEach { (key, value) -> target[key] = value }
        else preserved.forEach { key -> if (current.containsKey(key)) target[key] = current[key] }
        target.putAll(section.values.filterKeys { it !in preserved })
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
    private fun snapshot(context: Context, name: String, account: String, scopedOnly: Boolean = false): Map<String, Any?> {
        if (name == "resource_packages") return ResourcePluginStore.backup(context)
        if (name == "lumen_settings") return PortablePluginData.lumen(context).all.filterKeys { PortablePluginData.allowed(name, it) }
        if (name == "pan115_pending_groups") return context.getSharedPreferences("pan115_local_groups", 0).all.filterKeys { it == "groups_v1" }
        if (name == "cloud123_organize_prefs") return com.cloud123.app.core.OrganizePrefs.snapshot(context, account, scopedOnly)
        if (name == "cloud123_rename_presets") return RenamePresetStore.snapshot(context, account, scopedOnly)
        val data = AccountStorage.preferences(context, name, account).all.filterKeys { PortablePluginData.allowed(name, it) }.mapValues { (_, value) -> if (value is Set<*>) value.toSet() else value }.toMutableMap()
        if (name == "cloud123_media_library") {
            val file = AccountStorage.mediaLibraryFile(context, account)
            val atomic = AtomicFile(file)
            if (file.exists() || File(file.path + ".bak").exists()) {
                data["library_items"] = atomic.openRead().use { BoundedInput.read(it, MAX_BACKUP_BYTES.toLong()).toString(Charsets.UTF_8) }
            }
        }
        return data
    }

    private fun writeSection(context: Context, name: String, values: Map<String, Any?>, account: String, scopedOnly: Boolean = false) {
        if (name == "cloud123_organize_prefs") {
            com.cloud123.app.core.OrganizePrefs.restoreBackup(context, values, account, scopedOnly)
            return
        }
        if (name == "cloud123_rename_presets") {
            RenamePresetStore.restoreBackup(context, values, account, scopedOnly)
            return
        }
        if (name == "cloud123_media_library" && values.containsKey("library_items")) {
            val atomic = AtomicFile(AccountStorage.mediaLibraryFile(context, account))
            val text = values["library_items"] as? String
            if (text == null) atomic.delete() else {
                val stream = atomic.startWrite()
                try { stream.write(text.toByteArray(Charsets.UTF_8)); atomic.finishWrite(stream) }
                catch (error: Exception) { atomic.failWrite(stream); throw error }
            }
            MediaLibraryStore.externalWrite()
        }
        val editor = when (name) {
            "pan115_pending_groups" -> context.getSharedPreferences("pan115_local_groups", 0).edit().remove("groups_v1")
            "lumen_settings" -> PortablePluginData.lumen(context).let { prefs ->
                prefs.edit().also { edit ->
                    prefs.all.keys.filter { PortablePluginData.allowed(name, it) && it != "base_url" }.forEach { edit.remove(it) }
                }
            }
            else -> AccountStorage.preferences(context, name, account).edit().clear()
        }
        require(values.keys.all { PortablePluginData.allowed(name, it) })
        for ((key, value) in values.filterKeys { name != "cloud123_media_library" || it != "library_items" }) when (value) {
            null -> editor.remove(key)
            is String -> editor.putString(key, value)
            is Boolean -> editor.putBoolean(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is Double -> editor.putFloat(key, value.toFloat())
            is Set<*> -> editor.putStringSet(key, value.map { it as String }.toSet())
            else -> error("不允许的备份数据类型")
        }
        check(editor.commit()) { "写入 $name 失败，请检查可用空间" }
    }
    private fun reload(context: Context, account: String) {
        if (AccountStorage.namespace != account) return
        AppearanceStore.init(context)
        MiuixAppearance.notifyReload()
        LocalLibraryStore.init(context)
        AiSubtitlePrefs.notifyChanged()
        OnlineSubtitlePrefs.notifyChanged()
        ResourceSourcePrefs.notifyChanged()
        com.cloud123.app.core.LumenCredentialStore.notifyRestore()
        com.cloud123.app.core.DisplayPrefs.notifyHomeNavChanged()
        MediaLibraryStore.externalWrite()
        com.cloud123.app.AppGraph.reloadSavedShareLinks(account)
    }
}
