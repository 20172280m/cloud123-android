package com.cloud123.app.core

import android.content.Context

/**
 * 显示偏好：目前只有「文件页保险箱入口」。
 * 默认开启，长按底部「文件」页签切换并给触感反馈（对齐鸿蒙版）。
 */
object DisplayPrefs {
    private const val PREFS = "cloud123_display_prefs"
    private const val KEY_SAFE_BOX_ENTRY = "safe_box_entry_visible"

    fun safeBoxEntryVisible(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_SAFE_BOX_ENTRY, true)

    fun setSafeBoxEntryVisible(context: Context, visible: Boolean): Boolean {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_SAFE_BOX_ENTRY, visible).apply()
        return visible
    }
}
