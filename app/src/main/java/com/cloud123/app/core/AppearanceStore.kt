package com.cloud123.app.core

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 外观模式：跟随系统 / 浅色 / 深色，设置页即时生效并持久化。 */
enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
}

enum class UiStyle(val label: String) {
    MIUIX("Miuix"),
    CLASSIC("原有风格");

    companion object {
        const val KEY = "ui_style"
        fun fromStored(value: Any?): UiStyle = entries.firstOrNull { it.name == value } ?: MIUIX
    }
}

object AppearanceStore {
    private const val PREFS = "appearance"
    private const val KEY = "theme_mode"

    var mode: ThemeMode by mutableStateOf(ThemeMode.SYSTEM)
        private set

    var style: UiStyle by mutableStateOf(UiStyle.MIUIX)
        private set

    private lateinit var prefs: android.content.SharedPreferences

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val values = prefs.all
        mode = ThemeMode.entries.firstOrNull { it.name == values[KEY] } ?: ThemeMode.SYSTEM
        style = UiStyle.fromStored(values[UiStyle.KEY])
    }

    fun selectStyle(next: UiStyle) {
        style = next
        prefs.edit().putString(UiStyle.KEY, next.name).apply()
    }

    fun select(next: ThemeMode) {
        mode = next
        prefs.edit().putString(KEY, next.name).apply()
    }
}
