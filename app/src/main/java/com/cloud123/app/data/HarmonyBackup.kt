package com.cloud123.app.data

import org.json.JSONArray
import org.json.JSONObject
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** 只转换已核实的业务字段；平台缓存、凭据及未支持结构绝不直接写入 Android 分区。 */
internal object HarmonyBackup {
    private val known = setOf("cloud123_appearance", "cloud123_display", "cloud123_folder_sort",
        "cloud123_tags", "cloud123_favorites", "cloud123_file_notes_md", "cloud123_rename_presets",
        "cloud123_rename_recent", "cloud123_search_history", "cloud123_rename_file_history",
        "cloud123_organize", "cloud123_organize_records", "cloud123_media_playback",
        "cloud123_player_settings", "cloud123_file_meta")

    fun parse(root: JSONObject): BackupStore.Document {
        require(root.opt("app") == "123pan-backup" && root.opt("schema") is Int && root.getInt("schema") == 1) { "鸿蒙备份版本不受支持" }
        val created = number(root, "createdAt")
        require(created > 0) { "备份缺少生成时间" }
        val input = root.getJSONObject("sections")
        val result = linkedMapOf<String, MutableMap<String, Any?>>()
        val warnings = mutableListOf<String>()
        val converted = mutableListOf<String>()
        val library = JSONObject()
        var count = 0
        fun output(name: String) = result.getOrPut(name) { linkedMapOf() }
        fun done(label: String) { converted += label }
        for (name in input.keys()) {
            val data = input.getJSONObject(name)
            count += data.length()
            require(count <= BackupStore.MAX_ENTRIES) { "备份条目超过上限" }
            for (key in data.keys()) {
                require(key.isNotEmpty() && key.length <= BackupStore.MAX_KEY_LENGTH) { "备份字段名无效" }
                val value = data.get(key)
                if (value is String && value.trimStart().firstOrNull() in listOf('{', '[')) BackupValidation.depth(value)
                require(value is String || value is Boolean || value is Number && value.toDouble().isFinite()) { "鸿蒙备份字段类型无效：$name/$key" }
            }
            if (name !in known) { warnings += "未导入未知或敏感分区：$name"; continue }
            when (name) {
                "cloud123_appearance" -> if (data.has("themeChoice")) {
                    val value = string(data, "themeChoice")
                    require(value in listOf("system", "light", "dark")) { "主题设置无效" }
                    output("appearance")["theme_mode"] = value.uppercase(java.util.Locale.ROOT)
                    done("外观主题")
                }
                "cloud123_display" -> {
                    if (data.has("fileDisplayMode")) {
                        val mode = string(data, "fileDisplayMode")
                        require(mode in listOf("list", "tile")) { "列表模式无效" }
                        output("cloud123_browser")["tiled"] = mode == "tile"
                    }
                    if (data.has("safeBoxVisible")) output("cloud123_display_prefs")["safe_box_entry_visible"] = bool(data, "safeBoxVisible")
                    done("列表显示与保险箱入口")
                }
                "cloud123_search_history" -> if (data.has("search_history")) {
                    val terms = strings(JSONArray(string(data, "search_history"))).filter { it.isNotBlank() }.distinctBy { it.lowercase(java.util.Locale.ROOT) }
                    output("search_history")["terms"] = JSONArray(terms.take(10)).toString()
                    if (terms.size > 10) warnings += "搜索历史仅保留最近 10 条"
                    done("搜索历史")
                }
                "cloud123_folder_sort" -> if (data.has("sorts")) {
                    rows(JSONArray(string(data, "sorts"))).forEach { row ->
                        val id = string(row, "id").also { require(it.isNotEmpty() && it.length + 5 <= BackupStore.MAX_KEY_LENGTH) }
                        val key = string(row, "key").also { require(it in listOf("modified", "created", "name", "size")) }
                        output("cloud123_browser")["sort:$id"] = "${key.uppercase(java.util.Locale.ROOT)}:${bool(row, "ascending")}"
                    }
                    done("逐目录排序")
                }
                "cloud123_favorites" -> if (data.has("favorite_data")) {
                    val value = JSONObject(string(data, "favorite_data"))
                    val groups = rows(value.getJSONArray("groups"))
                    val groupIds = uniqueIds(groups, "id")
                    val parents = groups.associate { string(it, "id") to string(it, "parentId", "") }
                    groups.forEach { group ->
                        string(group, "name").also { require(it.isNotBlank()) }
                        number(group, "createdAt")
                        val seen = mutableSetOf(string(group, "id"))
                        var parent = parents[string(group, "id")].orEmpty()
                        while (parent.isNotEmpty()) {
                            require(parent in groupIds && seen.add(parent)) { "收藏分组包含缺失父级或循环" }
                            parent = parents[parent].orEmpty()
                        }
                    }
                    val items = rows(value.getJSONArray("items"))
                    uniqueIds(items, "fileId")
                    val favorites = JSONArray()
                    items.forEach { row ->
                        favorites.put(JSONObject().put("fileId", string(row, "fileId"))
                            .put("name", string(row, "name")).put("isFolder", bool(row, "isFolder"))
                            .put("size", number(row, "size")).put("parentId", "")
                            .put("note", string(row, "note")).put("favoritedAt", number(row, "favoritedAt"))
                            .put("groupId", string(row, "groupId").takeIf { it in groupIds }.orEmpty()))
                    }
                    library.put("favoriteGroups", JSONArray(groups)).put("favorites", favorites)
                    warnings += "鸿蒙收藏没有保存云端父目录；返回所在目录前需从云端重新定位"
                    done("收藏、分组及收藏备注")
                }
                "cloud123_tags" -> if (data.has("tag_data")) {
                    val value = JSONObject(string(data, "tag_data"))
                    val tags = rows(value.getJSONArray("tags"))
                    val ids = uniqueIds(tags, "id")
                    tags.forEach { string(it, "name"); string(it, "color"); number(it, "createdAt") }
                    val links = rows(value.getJSONArray("links"))
                    uniqueIds(links, "fileId")
                    val tagged = JSONArray()
                    links.forEach { row ->
                        val tagIds = strings(row.getJSONArray("tagIds"))
                        require(tagIds.all { it in ids }) { "标签关联引用了不存在的标签" }
                        tagged.put(JSONObject().put("fileId", string(row, "fileId")).put("name", "")
                            .put("isFolder", false).put("size", 0).put("parentId", "").put("tagIds", JSONArray(tagIds.distinct())))
                    }
                    library.put("tags", JSONArray(tags)).put("tagged", tagged)
                    warnings += "鸿蒙标签关联只有文件 ID；名称、大小和目录信息需联网刷新"
                    done("标签与文件关联")
                }
                "cloud123_file_notes_md" -> {
                    val notes = JSONObject()
                    for (key in data.keys()) {
                        if (!key.startsWith("note_") || key.length == 5) { warnings += "未导入文件备注字段：$key"; continue }
                        val note = JSONObject(string(data, key))
                        notes.put(key.substring(5), string(note, "content"))
                    }
                    library.put("notes", notes)
                    done("文件备注正文")
                }
                "cloud123_rename_presets" -> if (data.has("presets")) {
                    val presets = rows(JSONArray(string(data, "presets")))
                    uniqueIds(presets, "id")
                    val names = mutableSetOf<String>()
                    val convertedPresets = mutableListOf<UserRenamePreset>()
                    var incompatible = false
                    for (preset in presets) {
                        val name = string(preset, "name")
                        require(name.isNotBlank() && name.length <= 512 && names.add(name.lowercase(java.util.Locale.ROOT))) { "重命名预设名称无效或重复" }
                        val keepExtension = bool(preset, "keepExtension")
                        val rules = rows(preset.getJSONArray("rules"))
                        require(rules.isNotEmpty() && rules.size <= 1000) { "重命名预设规则数量无效" }
                        val mapped = rules.map { HarmonyRenameRule.convert(it) }
                        if (mapped.any { it == null }) {
                            incompatible = true
                            warnings += "未导入重命名预设「$name」：含尚未等价的模板、转换模式或未知规则字段，保留原有数据"
                            continue
                        }
                        convertedPresets += UserRenamePreset(name, mapped.filterNotNull(), created, keepExtension)
                    }
                    if (convertedPresets.size > 50) warnings += "重命名预设仅保留前50条"
                    // 存在任意不兼容组合时跳过整组，不能部分覆盖后丢掉旧组合；明确空集合允许清空。
                    if (!incompatible && (convertedPresets.isNotEmpty() || presets.isEmpty())) {
                        output("cloud123_rename_presets")["presets"] = Json { encodeDefaults = true }.encodeToString(convertedPresets.take(50))
                        done("兼容的重命名预设及保留扩展名选项")
                    } else if (incompatible) warnings += "重命名预设中存在不兼容组合，本次整组跳过以保留 Android 现有预设"
                }
                "cloud123_media_playback" -> {
                    val records = mutableListOf<JSONObject>()
                    for (key in data.keys()) {
                        if (!key.startsWith("play:") || key.length == 5) { warnings += "未导入播放字段：$key"; continue }
                        val row = JSONObject(string(data, key))
                        val record = JSONObject().put("etag", key.substring(5))
                        mapOf("id" to "fileId", "n" to "name", "pid" to "parentId").forEach { (from, to) -> record.put(to, string(row, from, "")) }
                        // 下载 URL 可能是临时签名链接，不跨设备还原。
                        record.put("downloadUrl", "")
                        mapOf("sz" to "size", "p" to "positionMs", "i" to "introSeconds", "o" to "outroSeconds", "d" to "durationMs", "u" to "updatedAt").forEach { (from, to) -> record.put(to, number(row, from, 0)) }
                        record.put("finished", number(row, "f", 0) == 1L).put("subtitlesDisabled", number(row, "sd", 0) == 1L)
                        records += record
                    }
                    val sorted = records.sortedByDescending { it.getLong("updatedAt") }
                    output("cloud123_playback")["records"] = JSONArray(sorted.take(256)).toString()
                    if (sorted.size > 256) warnings += "播放记录仅保留最近 256 条"
                    done("播放进度、完成标记与片头片尾")
                }
                "cloud123_player_settings" -> if (data.has("player_settings")) {
                    val settings = JSONObject(string(data, "player_settings"))
                    val target = output("cloud123_player_settings")
                    val booleans = mapOf("subtitleBackdrop" to "subBackdrop", "rememberAudioTrack" to "rememberAudio", "rememberSubtitle" to "rememberSubtitle",
                        "progressAlways" to "progressAlways", "autoSkipIntro" to "autoSkipIntro", "autoSkipOutro" to "autoSkipOutro", "immediateSkipIntro" to "immediateSkipIntro", "immediateSkipOutro" to "immediateSkipOutro")
                    booleans.forEach { (from, to) -> if (settings.has(from)) target[to] = bool(settings, from) }
                    val integers = mapOf("seekBackSeconds" to "seekBack", "seekForwardSeconds" to "seekForward", "controlsAutoHideSeconds" to "autoHide",
                        "audioBoost" to "audioBoost", "preloadNextPercent" to "preloadNext", "completionPercent" to "completionPercent")
                    integers.forEach { (from, to) -> if (settings.has(from)) target[to] = number(settings, from).also { require(it <= 10_000) }.toInt() }
                    val enums = mapOf("audioLang" to listOf("auto", "zh", "en", "ja", "ko"), "subtitleLang" to listOf("auto", "zh", "en", "ja", "ko"),
                        "fillMode" to listOf("fit", "crop", "stretch"), "playMode" to listOf("sequence", "off", "single", "loop", "shuffle"),
                        "playerOrientation" to listOf("auto", "landscape", "portrait"), "introOutroSource" to listOf("auto", "introdb", "theintrodb"))
                    enums.forEach { (key, choices) -> if (settings.has(key)) {
                        val value = string(settings, key).also { require(it in choices) { "播放枚举值无效：$key" } }
                        target[when (key) { "playerOrientation" -> "orientation"; "introOutroSource" -> "introSource"; else -> key }] = value
                    } }
                    if (settings.has("defaultSpeed")) target["defaultSpeed"] = (settings.get("defaultSpeed") as? Number)?.toFloat()?.also { require(it.isFinite() && it in 0.25f..8f) } ?: error("播放速度类型无效")
                    if (settings.has("aspectRatio")) target["aspectRatio"] = string(settings, "aspectRatio")
                    if (settings.has("progressTimeMode")) target["timeRemaining"] = string(settings, "progressTimeMode").also { require(it in listOf("total", "remaining")) } == "remaining"
                    warnings += "未导入 MPV 内核相关的硬解、缓存及精确跳转选项"
                    done("通用播放设置（不含 MPV 选项）")
                }
                "cloud123_organize" -> {
                    val target = output("cloud123_organize_prefs")
                    if (data.has("tmdb")) {
                        target["tmdb_api_key"] = string(JSONObject(string(data, "tmdb")), "apiKey")
                        target["tmdb_api_key_explicit"] = true
                    }
                    if (data.has("library")) {
                        val value = JSONObject(string(data, "library"))
                        target["library_root_id"] = string(value, "rootFolderId")
                        target["library_root_name"] = string(value, "rootFolderPath")
                        if (value.has("collectionFolder")) target["collection_folder"] = bool(value, "collectionFolder")
                    }
                    if (data.has("clean")) {
                        val value = JSONObject(string(data, "clean"))
                        target["clean_exclude_words"] = lines(value.getJSONArray("excludeWords"))
                        target["clean_drop_suffixes"] = lines(value.getJSONArray("dropSuffixes"))
                        target["clean_cleanup_source"] = bool(value, "cleanupSourceFolders")
                    }
                    if (data.has("recognition")) {
                        val value = JSONObject(string(data, "recognition"))
                        val wordRules = strings(value.getJSONArray("wordRules"))
                        try {
                            com.cloud123.app.core.RecognitionWords.validate(wordRules, com.cloud123.app.core.RecognitionWords.HARMONY)
                            target["recognition_word_rules"] = wordRules.joinToString("\n")
                            target["recognition_word_mode"] = com.cloud123.app.core.RecognitionWords.HARMONY
                        } catch (error: IllegalArgumentException) {
                            warnings += "识别词含不支持规则，整组保留Android当前数据：${error.message}"
                        }
                        target["recognition_special_groups"] = rows(value.getJSONArray("specialGroups")).joinToString("\n") { row -> packed(listOf(string(row, "name"), string(row, "note")), "\u001F") }
                        target["recognition_special_kinds"] = rows(value.getJSONArray("specialKindRules")).joinToString("\n") { row -> packed(listOf(string(row, "kind")) + strings(row.getJSONArray("keywords")), "\u001F") }
                        target["recognition_fixed_mappings"] = rows(value.getJSONArray("fixedMappings")).joinToString("\n") { row ->
                            packed(listOf(string(row, "groupKey"), string(row, "group"), string(row, "standard"), packed(strings(row.getJSONArray("aliases")), ",")), "\u001F")
                        }
                        target["recognition_category_rules"] = rows(value.getJSONArray("categories")).joinToString("\n") { row ->
                            val media = string(row, "media").also { require(it in listOf("movie", "tv")) }
                            val conditions = rows(row.getJSONArray("conditions")).joinToString(";") { condition ->
                                val field = string(condition, "field").also { require(it in listOf("genre_ids", "release_year", "original_language", "production_countries", "origin_country", "filename")) }
                                packed(listOf(field, string(condition, "value").also { require(';' !in it) }), "=")
                            }
                            packed(listOf(media, string(row, "name"), conditions), "\u001F")
                        }
                        done("整理识别词、固定映射、发布组、特别篇与分类规则")
                    }
                    if (data.has("naming")) {
                        val value = JSONObject(string(data, "naming"))
                        val supported = setOf("movie", "tv", "folder", "seasonFolder", "customizationText")
                        require(value.keys().asSequence().all { it in supported }) { "整理命名含未知字段，未导入" }
                        val aliases = mapOf("en_title" to "enTitle", "season_episode" to "seasonEpisode", "episode_title" to "episodeTitle", "tmdbid" to "tmdbId")
                        val rules = listOf("movie", "tv", "folder", "seasonFolder").map { from ->
                            val kind = if (from == "seasonFolder") "season" else from
                            val seen = mutableSetOf<String>()
                            val enabled = rows(value.getJSONArray(from)).mapNotNull { row ->
                                require(row.keys().asSequence().all { it in setOf("key", "enabled") }) { "整理命名规则含未知字段" }
                                val raw = string(row, "key")
                                val key = aliases[raw] ?: raw
                                require(key in com.cloud123.app.core.OrganizeNaming.fields(kind) && seen.add(key)) { "整理命名字段无效或重复：$raw" }
                                key.takeIf { bool(row, "enabled") }
                            }
                            (listOf(kind) + enabled).joinToString("\u001F")
                        }
                        val custom = string(value, "customizationText")
                        com.cloud123.app.core.OrganizeNaming.validate(rules, custom)
                        target["naming_rules"] = rules.joinToString("\n")
                        target["naming_customization"] = custom
                        done("四类整理命名字段顺序、开关及自定义文本")
                    }
                    done("TMDB Key、媒体库目标与清理规则")
                }
                "cloud123_file_meta" -> warnings += "不导入文件元数据缓存（由 Android 重新读取）"
                else -> warnings += "暂未转换分区：$name（保留 Android 当前数据）"
            }
        }
        if (library.length() > 0) output("local_library")["data"] = library.toString()
        val sections = result.filterValues { it.isNotEmpty() }.map { (name, values) ->
            BackupStore.Section(name, values, merge = true, jsonFields = if (name == "local_library") library.keys().asSequence().toSet() else emptySet())
        }
        require(sections.isNotEmpty()) { "鸿蒙备份没有可转换的数据；${warnings.joinToString("；")}" }
        return BackupStore.Document(created, sections, "鸿蒙", converted.distinct(), warnings.distinct())
    }

    private fun string(obj: JSONObject, key: String, fallback: String? = null): String {
        if (!obj.has(key) && fallback != null) return fallback
        return (obj.get(key) as? String) ?: throw IllegalArgumentException("备份字符串类型无效：$key")
    }
    private fun bool(obj: JSONObject, key: String): Boolean = obj.get(key) as? Boolean ?: throw IllegalArgumentException("备份开关类型无效：$key")
    private fun number(obj: JSONObject, key: String, fallback: Long? = null): Long {
        if (!obj.has(key) && fallback != null) return fallback
        val value = obj.get(key) as? Number ?: throw IllegalArgumentException("备份数字类型无效：$key")
        val d = value.toDouble()
        require(d.isFinite() && d >= 0 && d < Long.MAX_VALUE.toDouble() && d == value.toLong().toDouble()) { "备份整数无效：$key" }
        return value.toLong()
    }
    private fun rows(array: JSONArray): List<JSONObject> {
        require(array.length() <= BackupStore.MAX_ENTRIES) { "备份数组过长" }
        return (0 until array.length()).map { array.getJSONObject(it) }
    }
    private fun strings(array: JSONArray): List<String> {
        require(array.length() <= BackupStore.MAX_ENTRIES) { "备份数组过长" }
        return (0 until array.length()).map { array.get(it) as? String ?: throw IllegalArgumentException("备份列表必须是字符串") }
    }
    private fun packed(values: List<String>, delimiter: String): String {
        require(values.all { delimiter !in it && '\n' !in it && '\r' !in it && '\u001F' !in it }) { "备份词条包含不能无损转换的分隔符" }
        return values.joinToString(delimiter)
    }
    private fun lines(array: JSONArray): String = strings(array).onEach { require('\n' !in it && '\r' !in it && '\u001F' !in it) { "备份词条含换行" } }.joinToString("\n")
    private fun uniqueIds(rows: List<JSONObject>, key: String): Set<String> {
        val ids = rows.map { string(it, key).also { id -> require(id.isNotBlank()) { "备份 ID 为空" } } }
        require(ids.distinct().size == ids.size) { "备份包含重复 ID" }
        return ids.toSet()
    }
}
