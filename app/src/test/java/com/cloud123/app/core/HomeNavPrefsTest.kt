package com.cloud123.app.core

import android.content.SharedPreferences
import com.cloud123.app.data.BackupValidation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private class NavTestPrefs : SharedPreferences {
    private val map = linkedMapOf<String, Any?>()
    override fun getAll(): MutableMap<String, *> = map.toMutableMap()
    override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
    override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
    override fun contains(key: String?): Boolean = map.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private var cleared = false
        private val updates = linkedMapOf<String, Any?>()
        private val removed = linkedSetOf<String>()

        override fun putString(key: String?, value: String?): SharedPreferences.Editor = apply {
            if (key != null) {
                removed.remove(key)
                updates[key] = value
            }
        }
        override fun putStringSet(key: String?, values: MutableSet<String>?) = this
        override fun putInt(key: String?, value: Int) = this
        override fun putLong(key: String?, value: Long) = this
        override fun putFloat(key: String?, value: Float) = this
        override fun putBoolean(key: String?, value: Boolean) = this
        override fun remove(key: String?): SharedPreferences.Editor = apply {
            if (key != null) {
                updates.remove(key)
                removed += key
            }
        }
        override fun clear(): SharedPreferences.Editor = apply {
            cleared = true
            updates.clear()
            removed.clear()
        }
        override fun commit(): Boolean {
            if (cleared) map.clear()
            removed.forEach { map.remove(it) }
            updates.forEach { (k, v) -> if (v == null) map.remove(k) else map[k] = v }
            return true
        }
        override fun apply() {
            commit()
        }
    }
}

class HomeNavPrefsTest {
    @Test
    fun defaultsIncludeAllTabsAndRequireMine() {
        val prefs = NavTestPrefs()
        assertEquals(listOf(HomeTab.FILES, HomeTab.MEDIA_LIBRARY, HomeTab.RESOURCES, HomeTab.MINE), DisplayPrefs.visibleTabs(prefs))

        val saved = DisplayPrefs.setVisibleTabs(prefs, listOf(HomeTab.MEDIA_LIBRARY, HomeTab.FILES))
        assertEquals(listOf(HomeTab.FILES, HomeTab.MEDIA_LIBRARY, HomeTab.MINE), saved)
        assertEquals(saved, DisplayPrefs.visibleTabs(prefs))
    }

    @Test
    fun oldTransferAndShareChoicesMigrateIntoStorage() {
        assertEquals(HomeTab.dockTabs, HomeNavRules.decode("files,media,transfer,shares,resources,mine"))
        assertEquals("files,mine", HomeNavRules.encode(HomeNavRules.decode("transfer,shares,mine")))
        assertEquals("media,mine", HomeNavRules.encode(HomeNavRules.decode("media,mine")))
        assertFalse(HomeNavRules.canHide(HomeTab.dockTabs, HomeTab.SHARES))
    }

    @Test
    fun enforcesMinimumTwoTabsAndPinnedMine() {
        val minSet = listOf(HomeTab.FILES, HomeTab.MINE)
        assertFalse(HomeNavRules.canHide(minSet, HomeTab.MINE))
        assertFalse(HomeNavRules.canHide(minSet, HomeTab.FILES))
        assertEquals(minSet, HomeNavRules.toggle(minSet, HomeTab.FILES, false))
        assertEquals(minSet, HomeNavRules.toggle(minSet, HomeTab.MINE, false))

        val threeTabs = HomeNavRules.toggle(minSet, HomeTab.MEDIA_LIBRARY, true)
        assertEquals(listOf(HomeTab.FILES, HomeTab.MEDIA_LIBRARY, HomeTab.MINE), threeTabs)
        assertTrue(HomeNavRules.canHide(threeTabs, HomeTab.FILES))
        assertTrue(HomeNavRules.canHide(threeTabs, HomeTab.MEDIA_LIBRARY))
        assertFalse(HomeNavRules.canHide(threeTabs, HomeTab.MINE))

        val sharesOnlyPlusMine = HomeNavRules.toggle(threeTabs, HomeTab.FILES, false)
        assertEquals(listOf(HomeTab.MEDIA_LIBRARY, HomeTab.MINE), sharesOnlyPlusMine)
    }

    @Test
    fun resolvesFallbackTabAndValidatesBackups() {
        val visible = listOf(HomeTab.MEDIA_LIBRARY, HomeTab.MINE)
        assertEquals(HomeTab.MEDIA_LIBRARY, HomeNavRules.fallbackTab(HomeTab.FILES, visible))
        assertEquals(HomeTab.MINE, HomeNavRules.fallbackTab(HomeTab.MINE, visible))

        BackupValidation.validate("cloud123_display_prefs", DisplayPrefs.KEY_HOME_NAV_TABS, "files,shares,mine")
        BackupValidation.validate("cloud123_display_prefs", DisplayPrefs.KEY_FORCE_HIGH_REFRESH, true)
        assertThrows(IllegalArgumentException::class.java) {
            BackupValidation.validate("cloud123_display_prefs", DisplayPrefs.KEY_FORCE_HIGH_REFRESH, "yes")
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupValidation.validate("cloud123_display_prefs", DisplayPrefs.KEY_HOME_NAV_TABS, "unknown_tab,mine")
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupValidation.validate("cloud123_display_prefs", DisplayPrefs.KEY_HOME_NAV_TABS, 123)
        }
    }

    @Test
    fun selectsHighestRefreshRateKeepingCurrentResolution() {
        val modes = listOf(
            RefreshModeCandidate(modeId = 1, width = 1080, height = 2400, refreshRate = 60f),
            RefreshModeCandidate(modeId = 2, width = 1080, height = 2400, refreshRate = 120f),
            RefreshModeCandidate(modeId = 3, width = 1440, height = 3200, refreshRate = 144f),
        )
        val picked = RefreshRatePolicy.selectHighestMode(modes, currentWidth = 1080, currentHeight = 2400, currentModeId = 1)
        assertEquals(2, picked?.modeId)
        assertEquals(120f, picked?.refreshRate)

        val kept = RefreshRatePolicy.selectHighestMode(modes, currentWidth = 1080, currentHeight = 2400, currentModeId = 2)
        assertEquals(2, kept?.modeId)

        val fallback = RefreshRatePolicy.selectHighestMode(modes, currentWidth = 720, currentHeight = 1600)
        assertEquals(3, fallback?.modeId)
    }
}
