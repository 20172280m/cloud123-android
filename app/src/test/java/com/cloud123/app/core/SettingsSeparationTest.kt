package com.cloud123.app.core

import android.content.SharedPreferences
import com.cloud123.app.data.RenameHistoryItem
import com.cloud123.app.data.RenamePresetStore
import com.cloud123.app.data.RenameRule
import com.cloud123.app.data.RenameRuleType
import com.cloud123.app.data.UploadConflictPolicy
import com.cloud123.app.data.UserRenamePreset
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemorySharedPreferences : SharedPreferences {
    private val store = linkedMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = store.toMutableMap()
    override fun getString(key: String?, defValue: String?): String? = store[key] as? String ?: defValue
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
        (store[key] as? Set<*>)?.mapNotNull { it as? String }?.toMutableSet() ?: defValues
    override fun getInt(key: String?, defValue: Int): Int = store[key] as? Int ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = store[key] as? Long ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = store[key] as? Float ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = store[key] as? Boolean ?: defValue
    override fun contains(key: String?): Boolean = store.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private var clearFirst = false
        private val pending = linkedMapOf<String, Any?>()
        private val removals = linkedSetOf<String>()

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }
        override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = values?.toSet()
            }
        }
        override fun putInt(key: String?, value: Int): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }
        override fun putLong(key: String?, value: Long): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }
        override fun putFloat(key: String?, value: Float): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }
        override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor = apply {
            if (key != null) {
                removals.remove(key)
                pending[key] = value
            }
        }
        override fun remove(key: String?): SharedPreferences.Editor = apply {
            if (key != null) {
                pending.remove(key)
                removals += key
            }
        }
        override fun clear(): SharedPreferences.Editor = apply {
            clearFirst = true
            pending.clear()
            removals.clear()
        }
        override fun commit(): Boolean {
            if (clearFirst) store.clear()
            removals.forEach { store.remove(it) }
            pending.forEach { (k, v) -> if (v == null) store.remove(k) else store[k] = v }
            return true
        }
        override fun apply() {
            commit()
        }
    }
}

class SettingsSeparationTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun magnetTargetsSurviveReopenAndStayIsolatedAcrossDrivesAndAccounts() {
        val prefs = InMemorySharedPreferences()
        val plan = MagnetPlan(MagnetMode.PARALLEL, MagnetPlan.supported, 30)
        val folders = plan.providers.associateWith { MagnetFolder("alice", it.id + "-1", "视频 · ${it.shortLabel}") }
        val store = MagnetPlanStore(prefs)
        assertEquals(null, store.load())
        store.save(plan, folders)
        val other = MagnetFolder("bob", "0", "根目录")
        store.save(plan, mapOf(CloudProvider.PIKPAK to other))
        val reopened = MagnetPlanStore(prefs)
        assertEquals(plan, reopened.load())
        folders.forEach { (provider, folder) -> assertEquals(folder, reopened.folder(provider, "alice")) }
        assertEquals(other, reopened.folder(CloudProvider.PIKPAK, "bob"))
        assertEquals(null, reopened.folder(CloudProvider.GUANGYA, "bob"))
    }

    @Test
    fun renamePresetsAreSharedAcrossAccountsWhileHistoryStaysIsolated() {
        val shared = InMemorySharedPreferences()
        val account123 = InMemorySharedPreferences()
        val accountGuangya = InMemorySharedPreferences()

        RenamePresetStore.addPreset(
            shared = shared,
            scoped = account123,
            name = "影视媒体参数后缀",
            rules = listOf(RenameRule(RenameRuleType.MEDIA_META, metaParts = mutableListOf("resolutionTag", "videoCodec"))),
            keepExtension = true,
        )
        RenamePresetStore.appendHistory(
            scoped = account123,
            items = listOf(RenameHistoryItem("101", "old.mkv", "new.mkv", "0")),
        )

        val gyPresets = RenamePresetStore.presets(shared, accountGuangya)
        assertEquals(1, gyPresets.size)
        assertEquals("影视媒体参数后缀", gyPresets.single().name)
        assertTrue(RenamePresetStore.history(accountGuangya).isEmpty())
        assertEquals(1, RenamePresetStore.history(account123).size)

        RenamePresetStore.renamePreset(shared, accountGuangya, "影视媒体参数后缀", "通用媒体命名")
        assertEquals("通用媒体命名", RenamePresetStore.presets(shared, account123).single().name)

        RenamePresetStore.removePreset(shared, account123, "通用媒体命名")
        assertTrue(RenamePresetStore.presets(shared, accountGuangya).isEmpty())
    }

    @Test
    fun legacyAccountRenamePresetsMigrateOnceAndDoNotResurrectAfterDelete() {
        val shared = InMemorySharedPreferences()
        val legacy123 = InMemorySharedPreferences()
        val emptyGuangya = InMemorySharedPreferences()

        val legacyPayload = json.encodeToString(
            listOf(UserRenamePreset("老组合", listOf(RenameRule(RenameRuleType.REPLACE, find = "a", replaceWith = "b")))),
        )
        legacy123.edit().putString("presets", legacyPayload).commit()

        assertTrue(RenamePresetStore.presets(shared, emptyGuangya).isEmpty())
        val migrated = RenamePresetStore.presets(shared, legacy123)
        assertEquals(listOf("老组合"), migrated.map { it.name })
        assertEquals(listOf("老组合"), RenamePresetStore.presets(shared, emptyGuangya).map { it.name })

        RenamePresetStore.removePreset(shared, legacy123, "老组合")
        assertTrue(RenamePresetStore.presets(shared, legacy123).isEmpty())
    }

    @Test
    fun organizeRulesAndTmdbShareAcrossDrivesWhileLibraryRootStaysIsolated() {
        val shared = InMemorySharedPreferences()
        val prefs123 = InMemorySharedPreferences()
        val prefsGuangya = InMemorySharedPreferences()

        val customNaming = listOf(
            "movie\u001Ftitle\u001Fyear\u001FvideoFormat",
            "tv\u001Ftitle\u001FseasonEpisode",
            "folder\u001Ftitle\u001Fyear",
            "season\u001Fseason",
        )
        OrganizePrefs.save(
            shared = shared,
            scoped = prefs123,
            config = OrganizePrefs.Config(
                apiKey = "custom-tmdb-key",
                tmdbBaseUrl = "https://tmdb-mirror.example/3",
                rootId = "12345",
                rootName = "123电影库",
                archiveMode = true,
                namingRules = customNaming,
                wordRules = listOf("Foo => Bar"),
            ),
        )

        val gyInitial = OrganizePrefs.load(shared, prefsGuangya)
        assertEquals("custom-tmdb-key", gyInitial.apiKey)
        assertEquals("https://tmdb-mirror.example/3", gyInitial.tmdbBaseUrl)
        assertTrue(gyInitial.archiveMode)
        assertEquals(customNaming, gyInitial.namingRules)
        assertEquals(listOf("Foo => Bar"), gyInitial.wordRules)
        assertEquals("", gyInitial.rootId)

        OrganizePrefs.save(
            shared = shared,
            scoped = prefsGuangya,
            config = gyInitial.copy(rootId = "gy_dir_movies", rootName = "光鸭影视"),
        )

        val loaded123 = OrganizePrefs.load(shared, prefs123)
        val loadedGy = OrganizePrefs.load(shared, prefsGuangya)
        assertEquals("12345", loaded123.rootId)
        assertEquals("123电影库", loaded123.rootName)
        assertEquals("gy_dir_movies", loadedGy.rootId)
        assertEquals("光鸭影视", loadedGy.rootName)
        assertEquals("custom-tmdb-key", loadedGy.apiKey)

        val snap = OrganizePrefs.snapshot(shared, prefs123)
        assertFalse(snap.containsKey("__shared_migrated"))
        assertEquals("12345", snap["library_root_id"])
        assertEquals("custom-tmdb-key", snap["tmdb_api_key"])
    }

    @Test
    fun legacyOrganizePrefsMigrateWithoutOverwritingLaterAccounts() {
        val shared = InMemorySharedPreferences()
        val legacy123 = InMemorySharedPreferences()
        val emptyGy = InMemorySharedPreferences()

        legacy123.edit()
            .putString("tmdb_api_key", "legacy-key")
            .putBoolean("tmdb_api_key_explicit", true)
            .putBoolean("archive_mode", true)
            .putString("library_root_id", "999")
            .putString("library_root_name", "旧目录")
            .commit()

        assertEquals("", OrganizePrefs.load(shared, emptyGy).rootId)
        val loadedLegacy = OrganizePrefs.load(shared, legacy123)
        assertEquals("legacy-key", loadedLegacy.apiKey)
        assertTrue(loadedLegacy.archiveMode)
        assertEquals("999", loadedLegacy.rootId)

        val loadedGyAfter = OrganizePrefs.load(shared, emptyGy)
        assertEquals("legacy-key", loadedGyAfter.apiKey)
        assertTrue(loadedGyAfter.archiveMode)
        assertEquals("", loadedGyAfter.rootId)
    }

    @Test
    fun providerPrefsKeepEachDriveIndependent() {
        val prefs = InMemorySharedPreferences()
        assertEquals(UploadConflictPolicy.ASK, ProviderPrefs.uploadConflictPolicy(prefs, CloudProvider.CLOUD123))
        assertTrue(ProviderPrefs.guangyaFlashUploadEnabled(prefs))

        ProviderPrefs.setUploadConflictPolicy(prefs, CloudProvider.CLOUD123, UploadConflictPolicy.KEEP_BOTH)
        ProviderPrefs.setGuangyaFlashUploadEnabled(prefs, false)

        assertEquals(UploadConflictPolicy.KEEP_BOTH, ProviderPrefs.uploadConflictPolicy(prefs, CloudProvider.CLOUD123))
        assertEquals(UploadConflictPolicy.ASK, ProviderPrefs.uploadConflictPolicy(prefs, CloudProvider.GUANGYA))
        assertFalse(ProviderPrefs.guangyaFlashUploadEnabled(prefs))
    }
}
