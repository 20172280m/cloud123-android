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
}
