package com.cloud123.app.data

import com.cloud123.app.core.UiStyle

import org.json.JSONArray
import org.json.JSONObject

/** 导入前验证存储类型与嵌套业务结构，禁止把坏 JSON 写入后被各页面悄悄当成空库。 */
internal object BackupValidation {
    private val booleanPlayer = setOf("hwdec", "ffmpegAudioPrefer", "stereoDownmix", "preciseSeek", "showCenterSeekButtons", "timeRemaining", "subBackdrop", "rememberAudio", "rememberSubtitle", "progressAlways", "autoSkipIntro", "autoSkipOutro", "immediateSkipIntro", "immediateSkipOutro", "aiSubtitleEnabled", "aiSubtitleBilingual", "aiSubtitleRemoveFillers", "aiSubtitleRemoveSdh")
    private val integerPlayer = setOf("seekBack", "seekForward", "autoHide", "audioBoost", "preloadNext", "completionPercent", "subFontSize", "subPosition", "subDelay")
    private val stringPlayer = setOf("cacheLevel", "audioLang", "subtitleLang", "fillMode", "aspectRatio", "playMode", "orientation", "introSource", "aiSubtitleTargetLang")
    private val booleanOrganize = setOf("tmdb_api_key_explicit", "archive_mode", "collection_folder", "season_folder", "clean_cleanup_source")
    private val stringOrganize = setOf("tmdb_api_key", "tmdb_base_url", "library_root_id", "library_root_name", "clean_exclude_words", "clean_drop_suffixes", "recognition_word_rules", "recognition_word_mode", "recognition_special_groups", "recognition_special_kinds", "recognition_fixed_mappings", "naming_rules", "naming_customization", "recognition_category_rules")
    private val booleanMiuixUi = setOf("blur", "landscape_rail", "pure_black", "monet")
    private val stringMiuixUi = setOf("header", "dock", "feedback", "palette", "spec", "preset")
    private val booleanOnlineSub = setOf("thunder_enabled", "assrt_enabled", "subhd_enabled")
    private val booleanResourceSources = setOf("ext_catalog_enabled", "ext_image_xor_decode", "ext_plugin_enabled", "ext_title_auto_translate", "ext_catalog_grid_mode")
    private val stringResourceSources = setOf(
        "overrides_json", "custom_sources_json", "selected_source_id", "selected_section_id",
        "mikan_base_url", "hgeme_base_url", "last_save_provider", "last_save_folders_json",
        "whatslink_base_url", "ext_catalog_name", "ext_catalog_base_url", "ext_image_mirror_prefix",
        "ext_plugin_json", "ext_plugin_url", "ext_catalog_history_json", "ext_catalog_search_history_json",
        "ext_catalog_favorites_json", "ext_catalog_followed_actors_json", "ext_catalog_followed_collections_json",
    )

    fun depth(text: String, maximum: Int = 48) {
        var depth = 0; var quoted = false; var escaped = false
        for (c in text) {
            if (quoted) {
                if (escaped) escaped = false else if (c == '\\') escaped = true else if (c == '"') quoted = false
            } else when (c) {
                '"' -> quoted = true
                '[', '{' -> { depth++; require(depth <= maximum) { "备份 JSON 嵌套超过上限" } }
                ']', '}' -> { depth--; require(depth >= 0) { "备份 JSON 括号不匹配" } }
            }
        }
    }
    private fun obj(raw: String): JSONObject { depth(raw); return JSONObject(raw) }
    private fun arr(raw: String): JSONArray { depth(raw); return JSONArray(raw) }
    private fun rows(array: JSONArray, maximum: Int = BackupStore.MAX_ENTRIES): List<JSONObject> {
        require(array.length() <= maximum) { "备份业务集合超过上限" }
        return (0 until array.length()).map { array.get(it).also { value -> require(value is JSONObject) { "备份集合必须是对象" } } as JSONObject }
    }
    private fun typed(row: JSONObject, strings: Set<String> = emptySet(), numbers: Set<String> = emptySet(), bools: Set<String> = emptySet()) {
        strings.filter(row::has).forEach { require(row.get(it) is String) { "备份字段必须是字符串：$it" } }
        numbers.filter(row::has).forEach {
            val value = row.get(it)
            require((value is Int || value is Long) && (value as Number).toLong() >= 0) { "备份字段必须是非负整数：$it" }
        }
        bools.filter(row::has).forEach { require(row.get(it) is Boolean) { "备份字段必须是布尔值：$it" } }
    }
    private fun ids(rows: List<JSONObject>, key: String): Set<String> {
        val values = rows.map { row ->
            val id = row.get(key)
            require(id is String && id.isNotBlank() && id.length <= 512) { "备份标识无效：$key" }; id as String
        }
        require(values.toSet().size == values.size) { "备份包含重复标识：$key" }
        return values.toSet()
    }
    private fun strings(array: JSONArray) {
        require(array.length() <= BackupStore.MAX_ENTRIES)
        for (i in 0 until array.length()) require(array.get(i) is String) { "备份列表必须是字符串" }
    }
    fun validate(name: String, key: String, value: Any?) {
        if (value == null) return
        val expected = when (name) {
            "appearance" -> if (key == "theme_mode" || key == UiStyle.KEY) "string" else null
            "search_history" -> if (key == "terms") "string" else null
            "local_library" -> if (key == "data") "string" else null
            "cloud123_display_prefs" -> when (key) {
                com.cloud123.app.core.DisplayPrefs.KEY_SAFE_BOX_ENTRY -> "boolean"
                com.cloud123.app.core.DisplayPrefs.KEY_HOME_NAV_TABS -> "string"
                com.cloud123.app.core.DisplayPrefs.KEY_FORCE_HIGH_REFRESH -> "boolean"
                else -> null
            }
            "cloud123_player_settings" -> when (key) { in booleanPlayer -> "boolean"; in integerPlayer -> "int"; in stringPlayer -> "string"; "defaultSpeed" -> "float"; else -> null }
            "cloud123_playback", "cloud123_organize_records" -> if (key == "records") "string" else null
            "cloud123_rename_presets" -> if (key in setOf("presets", "history")) "string" else null
            "cloud123_organize_prefs" -> when (key) { in booleanOrganize -> "boolean"; in stringOrganize -> "string"; else -> null }
            "cloud123_media_library" -> when (key) { "library_items" -> "string"; "last_scan_at" -> "long"; "auto_scan_attempted" -> "boolean"; else -> null }
            "cloud123_browser" -> when { key == "tiled" -> "boolean"; key.startsWith("sort:") || key == "crumbs" -> "string"; else -> null }
            "miuix_ui" -> when (key) { in booleanMiuixUi -> "boolean"; in stringMiuixUi -> "string"; "scale" -> "int"; else -> null }
            "cloud123_ai_subtitle" -> if (key in setOf("base_url", "model")) "string" else null
            "cloud123_online_subtitle" -> when (key) { in booleanOnlineSub -> "boolean"; "subhd_domain" -> "string"; else -> null }
            "cloud123_resource_sources" -> when (key) { in booleanResourceSources -> "boolean"; in stringResourceSources -> "string"; else -> null }
            "yunhe_resource_modules" -> when { key == "order" -> "string"; key.startsWith("enabled_") -> "boolean"; else -> null }
            "yunhe_storage_home" -> when { key in setOf("warm", "recent", "saved_transfers") -> "boolean"; key.startsWith("tools_") -> "string"; else -> null }
            "yunhe_recent_files" -> if (key == "list") "string" else null
            "cloud_provider_individual_prefs" -> when {
                key.endsWith(":upload_conflict_policy") -> "string"
                key.endsWith(":guangya_flash_upload_enabled") -> "boolean"
                else -> null
            }
            "cloud123_offline_target" -> if (key in setOf("folder", "label")) "string" else null
            "pan115_local_groups" -> if (key == "groups_v1") "string" else null
            "yunhe_saved_share_links" -> if (key in setOf("items_v1", "transferred_v1", "dismissed_cloud_v1")) "string" else null
            "cloud123_music" -> if (key in setOf("playMode", "id", "name")) "string" else null
            "cloud123_zy" -> when (key) {
                "points" -> "int"
                "semi" -> "boolean"
                "folder", "name", "status", "note" -> "string"
                else -> null
            }
            else -> null
        }
        require(when (expected) { "string" -> value is String; "boolean" -> value is Boolean; "int" -> value is Int; "long" -> value is Long || value is Int; "float" -> value is Float || value is Double; else -> true }) { "备份字段类型无效：$name/$key" }
        if (value !is String) return
        when (name to key) {
            "appearance" to UiStyle.KEY -> require(UiStyle.entries.any { it.name == value }) { "界面风格无效" }
            "cloud123_display_prefs" to com.cloud123.app.core.DisplayPrefs.KEY_HOME_NAV_TABS ->
                com.cloud123.app.core.HomeNavRules.validateSerialized(value)
            "cloud123_organize_prefs" to "recognition_category_rules" -> com.cloud123.app.core.OrganizeCategories.validate(if (value.isBlank()) emptyList() else value.lines())
            "cloud123_organize_prefs" to "recognition_word_mode" -> require(value in setOf(com.cloud123.app.core.RecognitionWords.LITERAL, com.cloud123.app.core.RecognitionWords.HARMONY)) { "未知识别词模式" }
            "cloud123_organize_prefs" to "recognition_word_rules" -> com.cloud123.app.core.RecognitionWords.validate(value.lines(), com.cloud123.app.core.RecognitionWords.LITERAL)
            "cloud123_organize_prefs" to "naming_rules" -> com.cloud123.app.core.OrganizeNaming.validate(if (value.isBlank()) emptyList() else value.split('\n'), "")
            "cloud123_organize_prefs" to "naming_customization" -> com.cloud123.app.core.OrganizeNaming.validate(emptyList(), value)
            "search_history" to "terms" -> strings(arr(value))
            "cloud123_browser" to "crumbs" -> {
                val crumbs = rows(arr(value), 128)
                crumbs.forEach { typed(it, setOf("id", "name")) }
                if (crumbs.isNotEmpty()) require(crumbs.first().getString("id") == "0") { "浏览路径缺少根目录" }
                ids(crumbs, "id")
            }
            "local_library" to "data" -> localLibrary(obj(value))
            "cloud123_playback" to "records" -> {
                val records = rows(arr(value), 256); ids(records, "etag")
                records.forEach { typed(it, setOf("fileId", "name", "parentId", "downloadUrl"), setOf("size", "positionMs", "introSeconds", "introStartSeconds", "outroSeconds", "durationMs", "updatedAt"), setOf("finished", "subtitlesDisabled")) }
            }
            "cloud123_organize_records" to "records" -> {
                val records = rows(arr(value), 30); ids(records, "id")
                records.forEach { record ->
                    typed(record, setOf("folderId", "folderName", "title", "posterUrl", "mediaType"), setOf("createdAt", "updatedAt"))
                    val items = rows(record.getJSONArray("rows"), 2000); ids(items, "fileId")
                    items.forEach { row ->
                        typed(row, setOf("originalName", "targetName", "sourceParentId", "targetParentId"), bools = setOf("isFolder"))
                        require(row.getString("originalName").isNotBlank() && row.getString("targetName").isNotBlank())
                        if (row.has("sourceChain")) row.getJSONArray("sourceChain").let { chain ->
                            strings(chain); require(chain.length() <= 32)
                            for (i in 0 until chain.length()) require(chain.getString(i).let { it.isNotBlank() && it !in setOf(".", "..") && '/' !in it && '\\' !in it })
                        }
                    }
                }
            }
            "cloud123_rename_presets" to "presets" -> {
                val presets = rows(arr(value), 50)
                val names = presets.map { it.getString("name").lowercase(java.util.Locale.ROOT) }
                require(names.distinct().size == names.size && names.all { it.isNotBlank() }) { "重命名预设名称为空或重复" }
                presets.forEach { preset ->
                    typed(preset, setOf("name"), setOf("createdAt"), setOf("keepExtension"))
                    val rules = rows(preset.getJSONArray("rules"), 1000)
                    require(rules.isNotEmpty()) { "重命名预设缺少规则" }
                    rules.forEach { require(it.getString("type") in RenameRuleType.entries.map { type -> type.name }) }
                }
                // 使用真实反序列化模型验证所有已知规则字段的类型，未知字段保持前向兼容。
                kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString<List<UserRenamePreset>>(value)
            }
            "cloud123_rename_presets" to "history" -> {
                val history = rows(arr(value), 20)
                require(history.map { it.getLong("at") }.distinct().size == history.size) { "改名批次时间重复" }
                history.forEach { entry ->
                    typed(entry, numbers = setOf("at"))
                    val items = rows(entry.getJSONArray("items")); ids(items, "id")
                    items.forEach { typed(it, setOf("oldName", "newName", "parentId")) }
                }
                kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString<List<RenameHistoryEntry>>(value)
            }
            "cloud123_media_library" to "library_items" -> {
                val items = rows(arr(value)); ids(items, "key")
                var total = 0
                items.forEach { item ->
                    typed(item, setOf("mediaType", "title", "originalTitle", "year", "posterPath", "backdropPath", "overview", "genres", "collectionName", "folderId", "folderName", "parentId"), setOf("tmdbId", "runtimeMinutes", "seasonCount", "addedAt", "updatedAt"), setOf("isFolder"))
                    require(item.optString("mediaType", "movie") in setOf("movie", "tv"))
                    if (item.has("rating")) require(item.get("rating") is Number && item.getDouble("rating").isFinite())
                    val files = rows(item.getJSONArray("files")); total += files.size; require(total <= BackupStore.MAX_ENTRIES)
                    ids(files, "id"); files.forEach { typed(it, setOf("name", "etag", "parentId"), setOf("size", "season", "episode")) }
                }
            }
        }
        if (name == "cloud123_browser" && key.startsWith("sort:")) require(Regex("(MODIFIED|CREATED|NAME|SIZE):(true|false)").matches(value)) { "目录排序设置无效" }
    }
    private fun localLibrary(root: JSONObject) {
        fun collection(name: String) = if (root.has(name)) rows(root.getJSONArray(name)) else emptyList()
        val groups = collection("favoriteGroups"); val groupIds = ids(groups, "id")
        val parents = groups.associate { row ->
            typed(row, setOf("name", "parentId"), setOf("createdAt")); row.getString("id") to row.optString("parentId")
        }
        for (id in groupIds) {
            val seen = mutableSetOf(id); var parent = parents[id].orEmpty()
            while (parent.isNotEmpty()) {
                require(parent in groupIds && seen.add(parent)) { "收藏分组存在缺失父级或循环" }
                parent = parents[parent].orEmpty()
            }
        }
        val favorites = collection("favorites"); ids(favorites, "fileId")
        favorites.forEach {
            typed(it, setOf("name", "parentId", "note", "groupId"), setOf("size", "favoritedAt"), setOf("isFolder"))
            require(it.optString("groupId").let { group -> group.isEmpty() || group in groupIds }) { "收藏引用了不存在的分组" }
        }
        val tags = collection("tags"); val tagIds = ids(tags, "id")
        tags.forEach { typed(it, setOf("name", "color"), setOf("createdAt")) }
        val tagged = collection("tagged"); ids(tagged, "fileId")
        tagged.forEach { row ->
            typed(row, setOf("name", "parentId"), setOf("size"), setOf("isFolder"))
            val links = row.getJSONArray("tagIds"); strings(links)
            for (i in 0 until links.length()) require(links.getString(i) in tagIds) { "文件引用了不存在的标签" }
        }
        if (root.has("notes")) {
            val notes = root.getJSONObject("notes"); require(notes.length() <= BackupStore.MAX_ENTRIES)
            for (key in notes.keys()) require(key.isNotBlank() && key.length <= 512 && notes.get(key) is String) { "备注结构无效" }
        }
    }

    /** 临时签名 URL 不跨设备恢复，也不随备份导出。 */
    fun portable(name: String, key: String, value: Any?): Any? {
        if (name != "cloud123_playback" || key != "records" || value !is String) return value
        val array = arr(value)
        rows(array, 256).forEach { it.put("downloadUrl", "") }
        return array.toString()
    }
}
