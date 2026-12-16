package com.cloud123.app.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class HarmonyBackupTest {
    private fun backup(vararg sections: Pair<String, JSONObject>): String = JSONObject()
        .put("app", "123pan-backup").put("schema", 1).put("createdAt", 123)
        .put("sections", JSONObject().also { obj -> sections.forEach { obj.put(it.first, it.second) } }).toString()

    @Test fun mapsThemeDisplaySortAndSearchWithoutRawKeys() {
        val doc = BackupStore.parse(backup(
            "cloud123_appearance" to JSONObject().put("themeChoice", "dark"),
            "cloud123_display" to JSONObject().put("fileDisplayMode", "tile").put("safeBoxVisible", false),
            "cloud123_search_history" to JSONObject().put("search_history", "[\"abc\",\"ABC\",\"def\"]"),
            "cloud123_folder_sort" to JSONObject().put("sorts", "[{\"id\":\"12\",\"key\":\"name\",\"ascending\":true}]"),
        ))
        val values = doc.sections.associate { it.name to it.values }
        assertEquals("鸿蒙", doc.source)
        assertEquals("DARK", values.getValue("appearance")["theme_mode"])
        assertEquals(true, values.getValue("cloud123_browser")["tiled"])
        assertEquals("NAME:true", values.getValue("cloud123_browser")["sort:12"])
        assertEquals(false, values.getValue("cloud123_display_prefs")["safe_box_entry_visible"])
        assertEquals("[\"abc\",\"def\"]", values.getValue("search_history")["terms"])
        assertTrue(doc.sections.all { it.merge })
    }
    @Test fun notesOnlyPreserveFavoritesTagsAndOtherPreferences() {
        val doc = BackupStore.parse(backup("cloud123_file_notes_md" to JSONObject()
            .put("note_12", "{\"content\":\"备注\",\"name\":\"file\",\"updatedAt\":3}")))
        val section = doc.sections.single()
        val merged = BackupStore.materialize(section, mapOf("other" to true, "data" to "{\"favorites\":[{\"fileId\":\"8\"}],\"tags\":[],\"notes\":{\"old\":\"before\"}}"))
        val json = JSONObject(merged["data"] as String)
        assertEquals("8", json.getJSONArray("favorites").getJSONObject(0).getString("fileId"))
        assertTrue(json.has("tags"))
        assertEquals("备注", json.getJSONObject("notes").getString("12"))
        assertFalse(json.getJSONObject("notes").has("old"))
        assertEquals(true, merged["other"])
    }
    @Test fun playbackMapsCompactFieldsAndDropsSignedUrl() {
        val raw = JSONObject().put("id", "12").put("n", "video").put("pid", "7").put("du", "https://host/?secret=1")
            .put("p", 1500).put("i", 10).put("d", 3000).put("u", 12).put("f", 1)
        val doc = BackupStore.parse(backup("cloud123_media_playback" to JSONObject().put("play:abc", raw.toString())))
        val row = JSONArray(doc.sections.single().values["records"] as String).getJSONObject(0)
        assertEquals("abc", row.getString("etag"))
        assertEquals(1500L, row.getLong("positionMs"))
        assertEquals(10, row.getInt("introSeconds"))
        assertTrue(row.getBoolean("finished"))
        assertEquals("", row.getString("downloadUrl"))
    }
    @Test fun genericPlayerSettingsUseAndroidPreferenceTypesAndKeys() {
        val raw = JSONObject().put("defaultSpeed", 2).put("seekBackSeconds", 15)
            .put("progressTimeMode", "total").put("rememberAudioTrack", true).put("hwdec", false)
        val doc = BackupStore.parse(backup("cloud123_player_settings" to JSONObject().put("player_settings", raw.toString())))
        val values = doc.sections.single().values
        assertTrue(values["defaultSpeed"] is Float)
        assertTrue(values["seekBack"] is Int)
        assertEquals(false, values["timeRemaining"])
        assertEquals(true, values["rememberAudio"])
        assertFalse(values.containsKey("hwdec"))
        assertTrue(doc.warnings.isNotEmpty())
    }
    @Test fun reportsUnsupportedAndSensitiveSectionsWithoutWritingThem() {
        val doc = BackupStore.parse(backup("cloud123_appearance" to JSONObject().put("themeChoice", "light"),
            "cloud123_organize_records" to JSONObject().put("record", "{}"),
            "session" to JSONObject().put("token", "secret")))
        assertEquals(listOf("appearance"), doc.sections.map { it.name })
        assertEquals(2, doc.warnings.size)
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsStringBooleans() {
        BackupStore.parse(backup("cloud123_display" to JSONObject().put("safeBoxVisible", "false")))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsFractionalPlaybackCounters() {
        BackupStore.parse(backup("cloud123_media_playback" to JSONObject().put("play:abc", "{\"p\":1.5}")))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsGroupCycles() {
        val groups = "[{\"id\":\"a\",\"name\":\"A\",\"parentId\":\"b\",\"createdAt\":1},{\"id\":\"b\",\"name\":\"B\",\"parentId\":\"a\",\"createdAt\":1}]"
        BackupStore.parse(backup("cloud123_favorites" to JSONObject().put("favorite_data", "{\"groups\":$groups,\"items\":[]}")))
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsDanglingTags() {
        BackupStore.parse(backup("cloud123_tags" to JSONObject().put("tag_data", "{\"tags\":[],\"links\":[{\"fileId\":\"12\",\"tagIds\":[\"missing\"]}]}")))
    }
    @Test fun nativeAndroidStillReplacesRatherThanMerges() {
        val doc = BackupStore.parse("{\"schema\":2,\"sections\":{\"appearance\":{\"theme_mode\":\"DARK\"}}}")
        assertFalse(doc.sections.single().merge)
        assertEquals(mapOf("theme_mode" to "DARK"), BackupStore.materialize(doc.sections.single(), mapOf("old" to "value")))
    }
    @Test(expected = IllegalArgumentException::class) fun doesNotMaskCorruptOldLibraryDuringPartialImport() {
        val section = BackupStore.Section("local_library", mapOf("data" to "{\"notes\":{}}"), true, setOf("notes"))
        try { BackupStore.materialize(section, mapOf("data" to "broken")) }
        catch (e: org.json.JSONException) { throw IllegalArgumentException("损坏", e) }
    }
    @Test fun mapsSupportedRenamePresetsAndRetainsKeepExtensionChoice() {
        val rule = JSONObject(Json { encodeDefaults = true }.encodeToString(RenameRule(RenameRuleType.REPLACE, find = "a", replaceWith = "b"))).put("type", "replace")
        val preset = JSONObject().put("id", "p1").put("name", "组合").put("keepExtension", false).put("rules", JSONArray().put(rule))
        val doc = BackupStore.parse(backup("cloud123_rename_presets" to JSONObject().put("presets", JSONArray().put(preset).toString())))
        val row = JSONArray(doc.sections.single().values["presets"] as String).getJSONObject(0)
        assertFalse(row.getBoolean("keepExtension"))
        assertEquals("REPLACE", row.getJSONArray("rules").getJSONObject(0).getString("type"))
    }
    @Test fun unsupportedPresetIsReportedWithoutClearingCurrentPresets() {
        val preset = JSONObject().put("id", "p1").put("name", "模板").put("keepExtension", true)
            .put("rules", JSONArray().put(JSONObject().put("type", "replace").put("replaceWith", "{name}")))
        val doc = BackupStore.parse(backup("cloud123_appearance" to JSONObject().put("themeChoice", "dark"),
            "cloud123_rename_presets" to JSONObject().put("presets", JSONArray().put(preset).toString())))
        assertTrue(doc.sections.none { it.name == "cloud123_rename_presets" })
        assertTrue(doc.warnings.any { it.contains("模板") })
    }

    @Test fun mapsNamingFieldsAndExplicitDisabledGroupsWithoutFallback() {
        val naming = JSONObject().put("movie", JSONArray().put(JSONObject().put("key", "en_title").put("enabled", true)).put(JSONObject().put("key", "year").put("enabled", false)))
            .put("tv", JSONArray().put(JSONObject().put("key", "season_episode").put("enabled", true)))
            .put("folder", JSONArray().put(JSONObject().put("key", "tmdbid").put("enabled", true)))
            .put("seasonFolder", JSONArray()).put("customizationText", "自定义")
        val doc = BackupStore.parse(backup("cloud123_organize" to JSONObject().put("naming", naming.toString())))
        val values = doc.sections.single().values
        assertEquals("movie\u001FenTitle\ntv\u001FseasonEpisode\nfolder\u001FtmdbId\nseason", values["naming_rules"])
        assertEquals("自定义", values["naming_customization"])
    }

    @Test fun rejectsRepeatedNamingFieldsEvenWhenOneIsDisabled() {
        val naming = JSONObject().put("movie", JSONArray()
            .put(JSONObject().put("key","title").put("enabled",true))
            .put(JSONObject().put("key","title").put("enabled",false)))
            .put("tv",JSONArray()).put("folder",JSONArray()).put("seasonFolder",JSONArray()).put("customizationText","")
        try {
            BackupStore.parse(backup("cloud123_organize" to JSONObject().put("naming",naming.toString())))
            fail("must reject")
        } catch (_: IllegalArgumentException) { }
    }

    private fun recognition(vararg rules: String) = JSONObject().put("wordRules", JSONArray(rules.toList()))
        .put("specialGroups", JSONArray()).put("specialKindRules", JSONArray()).put("fixedMappings", JSONArray()).put("categories", JSONArray())
    @Test fun importedRecognitionRulesUseExplicitHarmonyMode() {
        val doc=BackupStore.parse(backup("cloud123_organize" to JSONObject().put("recognition",recognition("DDHDTV$ => QHStudio", "E <> $ >> EP+1").toString())))
        val values=doc.sections.single().values
        assertEquals("harmony",values["recognition_word_mode"])
        assertTrue((values["recognition_word_rules"] as String).contains("EP+1"))
    }
    @Test fun unsupportedRecognitionPreservesWholeExistingWordGroup() {
        val doc=BackupStore.parse(backup("cloud123_organize" to JSONObject().put("recognition",recognition("valid => changed", "(?<=E)01 => 2").toString())))
        assertTrue(doc.warnings.any { it.contains("识别词") })
        val merged=BackupStore.materialize(doc.sections.single(),mapOf("recognition_word_rules" to "old => keep", "recognition_word_mode" to "literal"))
        assertEquals("old => keep",merged["recognition_word_rules"])
        assertEquals("literal",merged["recognition_word_mode"])
    }

    @Test fun categoryExclusionAndRangeSyntaxSurvivesConversion() {
        val rules=JSONArray().put(JSONObject().put("media","movie").put("name","近期非预告").put("conditions",JSONArray()
            .put(JSONObject().put("field","release_year").put("value","2024-2020，!2023"))
            .put(JSONObject().put("field","filename").put("value","!trailer，!预告"))))
            .put(JSONObject().put("media","movie").put("name","其他").put("conditions",JSONArray()))
        val recognition=recognition().put("categories",rules)
        val doc=BackupStore.parse(backup("cloud123_organize" to JSONObject().put("recognition",recognition.toString())))
        val text=doc.sections.single().values["recognition_category_rules"] as String
        assertTrue(text.contains("release_year=2024-2020，!2023;filename=!trailer，!预告"))
        com.cloud123.app.core.OrganizeCategories.validate(text.lines())
    }

}
