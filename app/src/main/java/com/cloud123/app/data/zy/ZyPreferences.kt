package com.cloud123.app.data.zy

import android.content.Context
import com.cloud123.app.core.AccountStorage

internal class ZyPreferences(context: Context) {
    private val prefs = AccountStorage.preferences(context, "cloud123_zy")
    val folder get() = prefs.getString("folder", "0") ?: "0"
    val name get() = prefs.getString("name", "我的文件") ?: "我的文件"
    val points get() = prefs.getInt("points", 2)
    val status get() = prefs.getString("status", "连载中") ?: "连载中"
    val semiAuto get() = prefs.getBoolean("semi", false)
    val note get() = prefs.getString("note", "").orEmpty()
    fun setFolder(id: String, name: String) { prefs.edit().putString("folder", id).putString("name", name).apply() }
    fun save(points: Int, status: String, semi: Boolean, note: String) {
        prefs.edit().putInt("points", points).putString("status", status).putBoolean("semi", semi).putString("note", note).apply()
    }
}
