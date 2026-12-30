package com.cloud123.app.data

import org.junit.Assert.*
import org.junit.Test

class BackupStoreTest {
    @Test fun restoresLegacyBackupWithoutSystemDownloadIds() {
        val doc = BackupStore.parse("""{"schema":1,"createdAt":123,"sections":{"appearance":{"theme_mode":"DARK"},"cloud123_downloads":{"records":"[]"}}}""")
        assertEquals(123L, doc.createdAt)
        assertEquals(listOf("appearance"), doc.sections.map { it.name })
    }
    @Test fun preservesNumericPreferenceTypes() {
        val doc = BackupStore.parse("""{"schema":2,"sections":{"cloud123_player_settings":{"defaultSpeed":2,"seekBack":15,"testLong":20}},"types":{"cloud123_player_settings":{"defaultSpeed":"float","seekBack":"int","testLong":"long"}}}""")
        val values = doc.sections.single().values
        assertTrue(values["defaultSpeed"] is Float)
        assertTrue(values["seekBack"] is Int)
        assertTrue(values["testLong"] is Long)
    }
    @Test fun acceptsBom() {
        assertEquals(1, BackupStore.parse("\uFEFF" + """{"schema":1,"sections":{"appearance":{"theme_mode":"LIGHT"}}}""").totalEntries)
    }
    @Test fun neverImportsAuthenticationOrUploadSessions() {
        val doc = BackupStore.parse("""{"schema":2,"sections":{"appearance":{"theme_mode":"SYSTEM"},"session":{"token":"secret"},"cloud123_uploads":{"tasks":"secret"}}}""")
        assertEquals(listOf("appearance"), doc.sections.map { it.name })
    }
    @Test(expected = IllegalArgumentException::class) fun rejectsUnsupportedSchema() { BackupStore.parse("""{"schema":99,"sections":{}}""") }
    @Test(expected = IllegalArgumentException::class) fun rejectsNestedObjects() { BackupStore.parse("""{"schema":2,"sections":{"appearance":{"nested":{}}}}""") }
    @Test(expected = IllegalArgumentException::class) fun rejectsInvalidJson() { BackupStore.parse("not json") }
    @Test(expected = IllegalArgumentException::class) fun rejectsMissingSections() { BackupStore.parse("""{"schema":1}""") }
    @Test(expected = IllegalArgumentException::class) fun rejectsOverflowingInt() { BackupStore.parse("""{"schema":2,"sections":{"cloud123_player_settings":{"seekBack":99999999999}},"types":{"cloud123_player_settings":{"seekBack":"int"}}}""") }
    @Test(expected = IllegalArgumentException::class) fun rejectsNonStringSetItems() { BackupStore.parse("""{"schema":2,"sections":{"appearance":{"values":[1]}}}""") }
    @Test(expected = IllegalArgumentException::class) fun rejectsInvalidAppearance() { BackupStore.parse("""{"schema":2,"sections":{"appearance":{"theme_mode":"invalid"}}}""") }

    @Test fun parsesSchema3MultiAccountBackupWithoutTriggeringHarmony() {
        val ns = "a".repeat(64)
        val raw = """
        {
          "schema": 3,
          "format": "yunhe-android",
          "createdAt": 1700000000000,
          "sections": {
            "appearance": {"theme_mode": "DARK"},
            "miuix_ui": {"blur": true, "scale": 100, "palette": "blue"},
            "cloud123_player_settings": {"showCenterSeekButtons": true},
            "cloud123_organize_prefs": {"tmdb_base_url": "https://tmdb.example"},
            "yunhe_storage_home": {"warm": true, "recent": true, "tools_123": "a,b"},
            "yunhe_resource_modules": {"order": "mikan,magnet", "enabled_mikan": true},
            "cloud_provider_individual_prefs": {"123:upload_conflict_policy": "rename", "guangya:guangya_flash_upload_enabled": true},
            "pan115_local_groups": {"groups_v1": "[]"},
            "cloud123_music": {"playMode": "LOOP"},
            "cloud123_zy": {"points": 5, "semi": false, "name": "demo"}
          },
          "types": {
            "miuix_ui": {"blur": "boolean", "scale": "int", "palette": "string"},
            "cloud123_player_settings": {"showCenterSeekButtons": "boolean"},
            "yunhe_storage_home": {"warm": "boolean", "recent": "boolean", "tools_123": "string"},
            "yunhe_resource_modules": {"order": "string", "enabled_mikan": "boolean"},
            "cloud_provider_individual_prefs": {"123:upload_conflict_policy": "string", "guangya:guangya_flash_upload_enabled": "boolean"},
            "cloud123_zy": {"points": "int", "semi": "boolean", "name": "string"}
          },
          "accounts": {
            "$ns": {
              "sections": {
                "search_history": {"terms": "[\"dune\"]"},
                "local_library": {"data": "{\"favorites\":[{\"fileId\":\"42\",\"name\":\"Dune\"}]}"}
              },
              "types": {
                "search_history": {"terms": "string"},
                "local_library": {"data": "string"}
              }
            }
          }
        }
        """.trimIndent()
        val doc = BackupStore.parse(raw)
        assertEquals("云合 Android（多账号）", doc.source)
        assertEquals(1, doc.accountCount)
        assertEquals(listOf("search_history", "local_library"), doc.accountBundles.getValue(ns).map { it.name })
        assertTrue(doc.summaryLabel.contains("1 个账号分区"))
    }

    @Test fun stripsSensitiveAndCacheKeysOnParseAndPreservesLocalOnMaterialize() {
        val raw = """
        {
          "schema": 3,
          "format": "yunhe-android",
          "sections": {
            "cloud123_ai_subtitle": {"base_url": "https://api.example/v1", "model": "gpt", "api_key": "sk-secret"},
            "cloud123_online_subtitle": {"thunder_enabled": true, "assrt_enabled": false, "assrt_api_token": "tok-123", "subhd_cookie": "ck=1"},
            "cloud123_resource_sources": {"mikan_base_url": "https://mikan.example", "site_verification_json": "{\"v\":1}", "ext_title_cache_json": "{\"t\":1}"}
          }
        }
        """.trimIndent()
        val doc = BackupStore.parse(raw)
        val byName = doc.sections.associateBy { it.name }
        assertFalse(byName.getValue("cloud123_ai_subtitle").values.containsKey("api_key"))
        assertFalse(byName.getValue("cloud123_online_subtitle").values.containsKey("assrt_api_token"))
        assertFalse(byName.getValue("cloud123_online_subtitle").values.containsKey("subhd_cookie"))
        assertFalse(byName.getValue("cloud123_resource_sources").values.containsKey("site_verification_json"))
        assertFalse(byName.getValue("cloud123_resource_sources").values.containsKey("ext_title_cache_json"))

        val mergedAi = BackupStore.materialize(
            byName.getValue("cloud123_ai_subtitle"),
            mapOf("base_url" to "https://old/v1", "api_key" to "local-key"),
        )
        assertEquals("local-key", mergedAi["api_key"])
        assertEquals("https://api.example/v1", mergedAi["base_url"])

        val mergedOnline = BackupStore.materialize(
            BackupStore.Section("cloud123_online_subtitle", mapOf("thunder_enabled" to true, "assrt_api_token" to "bad-incoming")),
            mapOf("assrt_api_token" to "local-token", "subhd_cookie" to "local-cookie"),
        )
        assertEquals("local-token", mergedOnline["assrt_api_token"])
        assertEquals("local-cookie", mergedOnline["subhd_cookie"])
    }

    @Test(expected = IllegalArgumentException::class) fun rejectsInvalidAccountNamespaceInSchema3() {
        BackupStore.parse("""{"schema":3,"format":"yunhe-android","sections":{},"accounts":{"bad-ns":{"sections":{"search_history":{"terms":"[]"}}}}}""")
    }
}
