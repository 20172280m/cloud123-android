package com.cloud123.app.core

import android.content.SharedPreferences

internal enum class MagnetMode(val label: String) {
    SEQUENTIAL("依次尝试"), PARALLEL("同时离线"), MANUAL("仅转存"),
}

internal data class MagnetPlan(
    val mode: MagnetMode,
    val providers: List<CloudProvider>,
    val waitSeconds: Int = 15,
) {
    fun encode(): String = listOf(mode.name, waitSeconds, providers.joinToString(",") { it.id }).joinToString("|")

    companion object {
        val supported = listOf(CloudProvider.PIKPAK, CloudProvider.PAN115, CloudProvider.GUANGYA)
        val timeouts = listOf(8, 15, 30, 60)

        fun decode(raw: String?): MagnetPlan? {
            val parts = raw?.split('|') ?: return null
            if (parts.size != 3) return null
            val mode = MagnetMode.entries.find { it.name == parts[0] } ?: return null
            val wait = parts[1].toIntOrNull()?.takeIf { it in timeouts } ?: return null
            val selected = parts[2].split(',').mapNotNull { id -> supported.find { it.id == id } }.distinct()
            if (mode != MagnetMode.MANUAL && selected.isEmpty()) return null
            return MagnetPlan(mode, selected, wait)
        }
    }
}

internal data class MagnetFolder(val namespace: String, val id: String, val name: String)

/** 自动离线目录按网盘和账号隔离，手动转存的临时选择不会修改它。 */
internal class MagnetPlanStore(private val prefs: SharedPreferences) {
    fun load() = MagnetPlan.decode(prefs.getString("magnet_play_plan", null))

    private fun key(provider: CloudProvider, namespace: String) = "magnet_play_folder_${provider.id}_$namespace"

    fun folder(provider: CloudProvider, namespace: String): MagnetFolder? {
        val key = key(provider, namespace)
        val id = prefs.getString(key, null) ?: return null
        val name = prefs.getString("${key}_name", null).orEmpty().ifBlank { if (id == "0") "根目录" else id }
        return MagnetFolder(namespace, id, name)
    }

    fun save(plan: MagnetPlan, folders: Map<CloudProvider, MagnetFolder>) {
        val editor = prefs.edit().putString("magnet_play_plan", plan.encode())
        for ((provider, folder) in folders) {
            if (folder.namespace.isBlank()) continue
            val key = key(provider, folder.namespace)
            editor.putString(key, folder.id).putString("${key}_name", folder.name)
        }
        editor.apply()
    }
}
