package com.cloud123.app.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BackupValidationTest {
    private fun backup(name: String, key: String, value: Any): String = JSONObject().put("schema", 2)
        .put("sections", JSONObject().put(name, JSONObject().put(key, value))).toString()
    private fun reject(block: () -> Unit) {
        try { block(); fail("must reject") } catch (_: Exception) { }
    }
    private fun library(value: String) = BackupStore.parse(backup("local_library", "data", value))
    @Test fun rejectsPlayerWrongTypesEvenWithoutExistingPreferences() {
        for ((key, value) in listOf("rememberAudio" to "true", "seekBack" to 1.5, "defaultSpeed" to "2.0", "playMode" to false)) {
            reject { BackupStore.parse(backup("cloud123_player_settings", key, value)) }
        }
    }
    @Test fun rejectsWrongKnownPartitionShape() {
        reject { BackupStore.parse("""{"schema":2,"sections":{"local_library":"broken","appearance":{"theme_mode":"LIGHT"}}}""") }
    }
    @Test fun rejectsTypeLabelsThatDoNotMatchPayload() {
        reject { BackupStore.parse("""{"schema":2,"sections":{"appearance":{"other":true}},"types":{"appearance":{"other":"string"}}}""") }
        reject { BackupStore.parse("""{"schema":2,"sections":{"appearance":{"other":12}},"types":{"appearance":{"other":"mystery"}}}""") }
    }
    @Test fun validatesStoredInterfaceStyleInAppearanceBackup() {
        BackupStore.parse(backup("appearance", "ui_style", "MIUIX"))
        BackupStore.parse(backup("appearance", "ui_style", "CLASSIC"))
        reject { BackupStore.parse(backup("appearance", "ui_style", "unknown")) }
        reject { BackupStore.parse(backup("appearance", "ui_style", 1)) }
    }

    @Test fun rejectsFractionalAndStringSchema() {
        for (schema in listOf("2.5", "\"2\"")) reject {
            BackupStore.parse("""{"schema":$schema,"sections":{"appearance":{"theme_mode":"LIGHT"}}}""")
        }
    }
    @Test fun rejectsCorruptNestedJsonAndWrongLibraryCollection() {
        reject { library("broken") }
        reject { library("""{"favorites":{}}""") }
        reject { library("""{"favorites":[12]}""") }
        reject { library("""{"notes":{"12":false}}""") }
    }
    @Test fun rejectsRepeatedFileIdentity() {
        reject { library("""{"favorites":[{"fileId":"1"},{"fileId":"1"}]}""") }
    }
    @Test fun rejectsMissingAndCyclicGroupParents() {
        reject { library("""{"favoriteGroups":[{"id":"a","parentId":"missing"}]}""") }
        reject { library("""{"favoriteGroups":[{"id":"a","parentId":"b"},{"id":"b","parentId":"a"}]}""") }
        reject { library("""{"favorites":[{"fileId":"f","groupId":"missing"}]}""") }
    }
    @Test fun acceptsLegacyLibraryWithAbsentOptionalCollections() {
        val document = library("""{"favorites":[{"fileId":"f","name":"file"}],"notes":{"f":"hello"}}""")
        assertEquals(1, document.totalEntries)
    }
    @Test fun rejectsDanglingTagsAndIncorrectFlags() {
        reject { library("""{"tagged":[{"fileId":"1","tagIds":["missing"]}]}""") }
        reject { library("""{"favorites":[{"fileId":"1","isFolder":"false"}]}""") }
    }
    @Test fun removesSignedPlaybackUrlOnNativeImportAndPortableExport() {
        val original = """[{"etag":"abc","fileId":"12","downloadUrl":"https://host/?token=secret","positionMs":1200}]"""
        val document = BackupStore.parse(backup("cloud123_playback", "records", original))
        val row = JSONArray(document.sections.single().values["records"] as String).getJSONObject(0)
        assertEquals("", row.getString("downloadUrl"))
        assertEquals(1200L, row.getLong("positionMs"))
        assertFalse((BackupValidation.portable("cloud123_playback", "records", original) as String).contains("secret"))
    }
    @Test fun rejectsNegativeOrFractionalPlaybackCounters() {
        for (counter in listOf("-1", "1.5")) reject {
            BackupStore.parse(backup("cloud123_playback", "records", """[{"etag":"abc","positionMs":$counter}]"""))
        }
    }
    @Test fun rejectsExcessiveJsonDepthButIgnoresBracesInQuotedStrings() {
        reject { BackupStore.parse("[".repeat(60) + "0" + "]".repeat(60)) }
        BackupValidation.depth(JSONObject().put("text", "[".repeat(100) + "\"\\").toString())
        reject { BackupStore.parse(backup("local_library", "data", "{\"unknown\":" + "[".repeat(60) + "0" + "]".repeat(60) + "}")) }
    }
    @Test fun validatesMediaLibraryBodyInsteadOfOnlyItsPreferences() {
        val items = """[{"key":"m:1","mediaType":"movie","rating":8.5,"files":[{"id":"1","name":"movie.mkv","size":42}]}]"""
        assertEquals(1, BackupStore.parse(backup("cloud123_media_library", "library_items", items)).totalEntries)
        reject { BackupStore.parse(backup("cloud123_media_library", "library_items", items.replace("\"size\":42", "\"size\":-42"))) }
    }
    @Test fun checksRenameRuleModelTypesAndUnknownRuleTypes() {
        val valid = """[{"name":"preset","rules":[{"type":"REPLACE","find":"a"}]}]"""
        BackupStore.parse(backup("cloud123_rename_presets", "presets", valid))
        reject { BackupStore.parse(backup("cloud123_rename_presets", "presets", valid.replace("REPLACE", "UNKNOWN"))) }
        reject { BackupStore.parse(backup("cloud123_rename_presets", "presets", valid.replace("\"find\":\"a\"", "\"enabled\":\"yes\""))) }
    }
    @Test fun rejectsUnsafeAndWronglyTypedRestoreChain() {
        val base = """[{"id":"record","rows":[{"fileId":"f","originalName":"a","targetName":"b","sourceChain":CHAIN}]}]"""
        for (chain in listOf("[\"..\"]", "[\"a/b\"]", "\"wrong\"")) reject {
            BackupStore.parse(backup("cloud123_organize_records", "records", base.replace("CHAIN", chain)))
        }
    }
    @Test fun validatesMergedLibraryReferencesBeforeWriting() {
        val section = BackupStore.Section("local_library", mapOf("data" to """{"tags":[],"tagged":[]}"""), true, setOf("tags", "tagged"))
        val merged = BackupStore.materialize(section, mapOf("data" to """{"favorites":[{"fileId":"f"}],"notes":{"f":"keep"},"tags":[{"id":"old"}],"tagged":[]}"""))
        BackupValidation.validate("local_library", "data", merged["data"])
        assertEquals("keep", JSONObject(merged["data"] as String).getJSONObject("notes").getString("f"))
    }
    @Test fun oldAndroidWordRulesKeepLiteralModeWhenRestored() {
        val document = BackupStore.parse(backup("cloud123_organize_prefs", "recognition_word_rules", "DDHDTV$ => New"))
        assertEquals("literal", document.sections.single().values["recognition_word_mode"])
        val merged = BackupStore.materialize(document.sections.single(), mapOf("recognition_word_mode" to "harmony"))
        assertEquals("literal", merged["recognition_word_mode"])
    }
    @Test fun rejectsUnsupportedExplicitHarmonyRegexBeforeAnyRestoreWrites() {
        val raw = JSONObject().put("schema",2).put("sections",JSONObject().put("cloud123_organize_prefs",JSONObject()
            .put("recognition_word_rules","(?<=E)01 => 2").put("recognition_word_mode","harmony"))).toString()
        reject { BackupStore.parse(raw) }
    }

}
