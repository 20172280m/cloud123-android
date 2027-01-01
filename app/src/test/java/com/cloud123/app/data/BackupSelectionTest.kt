package com.cloud123.app.data

import org.junit.Assert.*
import org.junit.Test

class BackupSelectionTest {
    @Test fun groupDataBelongsOnlyToItsAccount() {
        assertTrue("pan115_local_groups" in BackupStore.ACCOUNT_SECTIONS)
        assertFalse("pan115_local_groups" in BackupStore.GLOBAL_SECTIONS)
        val ns = "b".repeat(64)
        val doc = BackupStore.parse("""{"schema":4,"sections":{},"accounts":{"$ns":{"sections":{"pan115_local_groups":{"groups_v1":"[]"}}}}}""")
        assertEquals("pan115_local_groups", doc.accountBundles.getValue(ns).single().name)
    }
    @Test fun oldGroupsStayUnassigned() {
        val doc = BackupStore.parse("""{"schema":3,"sections":{"pan115_local_groups":{"groups_v1":"[]"}}}""")
        assertEquals("pan115_pending_groups", doc.sections.single().name)
    }
    @Test fun supportsShelfAndPackages() {
        assertTrue(BackupStore.GLOBAL_SECTIONS.containsAll(listOf("plugin_shelves", "resource_shelf", "resource_packages", "lumen_settings")))
        val doc = BackupStore.parse("""{"schema":3,"sections":{"resource_shelf":{"recent":"[]","subscriptions":"[]","checked":123},"plugin_shelves":{"test":"{}"}}}""")
        assertEquals(123L, doc.sections.first { it.name == "resource_shelf" }.values["checked"])
    }
    @Test fun neverImportsLumenSecrets() {
        val doc = BackupStore.parse("""{"schema":3,"sections":{"lumen_settings":{"guest_token_v1":"old","target_folder_count":2,"cookie":"x"}}}""")
        assertEquals(mapOf("target_folder_count" to 2), doc.sections.single().values)
    }
    @Test(expected=IllegalArgumentException::class) fun malformedShelfCannotReplaceUserData() {
        BackupStore.parse("""{"schema":3,"sections":{"appearance":{"theme_mode":"LIGHT"},"resource_shelf":{"recent":"[{}]"}}}""")
    }
    @Test fun categoriesCoverEverySectionExactlyOnce() {
        val names = BackupPart.entries.flatMap { it.sections.toList() }
        assertEquals(names.toSet(), BackupStore.SECTIONS.toSet())
        assertEquals(names.size, names.distinct().size)
    }
    @Test fun selectedRestoreKeepsOnlyRequestedAccountsAndCountsItems() {
        val group = """[{"id":"x","name":"demo","updatedAtMs":1,"members":[]}]"""
        val bundle = listOf(BackupStore.Section("pan115_local_groups", mapOf("groups_v1" to group)),
            BackupStore.Section("search_history", mapOf("terms" to "[]")))
        val doc = BackupStore.Document(0L,listOf(BackupStore.Section("appearance", mapOf("theme_mode" to "DARK"))),
            accountBundles = mapOf("b".repeat(64) to bundle, "a".repeat(64) to bundle))
        val subset = doc.select(setOf(BackupPart.GROUPS))
        assertTrue(subset.sections.isEmpty())
        assertEquals(mapOf(BackupPart.GROUPS to 2), subset.counts())
        assertTrue(subset.accountBundles.values.all { it.single().name == "pan115_local_groups" })
        assertTrue(doc.select(setOf(BackupPart.DISPLAY)).accountBundles.isEmpty())
        assertTrue(runCatching { doc.select(emptySet()) }.isFailure)
    }
    @Test fun pendingGroupsDoNotReplaceNewerLocalEdits() {
        val group = """[{"id":"x","name":"new","updatedAtMs":1,"members":[]}]"""
        val merged = com.cloud123.app.data.pan115.LegacyGroups.merge(group, group.replace("new","old"))
        assertEquals("new", com.cloud123.app.data.pan115.LegacyGroups.decode(merged).single().name)
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsInvalidPackageName() {
        BackupStore.parse("""{"schema":4,"sections":{"resource_packages":{"../x":""}}}""")
    }
    @Test(expected=IllegalArgumentException::class) fun refusesNonSiteAddresses() {
        BackupStore.parse("""{"schema":4,"sections":{"lumen_settings":{"base_url":"file:///x"}}}""")
    }
}
