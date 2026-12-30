package com.cloud123.app.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 支持切换的网盘数据源。各自独立保留会话与本地分区。 */
enum class CloudProvider(
    val id: String,
    val displayName: String,
    val shortLabel: String,
) {
    CLOUD123("cloud123", "123云盘", "123"),
    GUANGYA("guangya", "光鸭云盘", "光鸭"),
    PAN115("pan115", "115网盘", "115"),
    BAIDU("baidu", "百度网盘", "百度"),
    PIKPAK("pikpak", "PikPak", "PikPak"),
    QUARK("quark", "夸克网盘", "夸克");

    companion object {
        fun fromId(raw: String?): CloudProvider =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: CLOUD123
    }
}

/** 校验云端文件/目录 ID：123 与 115 为正整数（root="0"），光鸭与 PikPak 为非空安全字符串，百度为 "/" 起始路径或回收站数字 fs_id（root="0"）。 */
internal fun validCloudFileId(
    id: String,
    provider: CloudProvider = CloudProvider.CLOUD123,
    rootAllowed: Boolean = false,
): Boolean = when (provider) {
    CloudProvider.CLOUD123, CloudProvider.PAN115 ->
        id.toLongOrNull()?.let { (it > 0L || (rootAllowed && it == 0L)) && id == it.toString() } == true
    CloudProvider.GUANGYA, CloudProvider.PIKPAK ->
        (rootAllowed && (id == "0" || (provider == CloudProvider.PIKPAK && id.isEmpty()))) ||
            (id.isNotBlank() && id != "*" && id != "." && id != ".." && !id.contains('/') && !id.contains('\\'))
    CloudProvider.QUARK ->
        (rootAllowed && id == "0") ||
            (id.isNotBlank() && id != "0" && id != "*" && id != "." && id != ".." && !id.contains('/') && !id.contains('\\'))
    CloudProvider.BAIDU ->
        (rootAllowed && (id == "0" || id == "/")) ||
            (id.startsWith("/") && id.length > 1 && id.split('/').none { it == ".." } && !id.contains('\\')) ||
            (id.toLongOrNull()?.let { it > 0L && id == it.toString() } == true)
}

/** 持久化当前激活的网盘数据源，跨启动恢复。 */
class CloudProviderStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(CloudProvider.fromId(prefs.getString(KEY_ACTIVE, null)))
    val state: StateFlow<CloudProvider> = _state.asStateFlow()
    val current: CloudProvider get() = _state.value

    fun set(provider: CloudProvider) {
        if (_state.value == provider && prefs.getString(KEY_ACTIVE, null) == provider.id) return
        check(prefs.edit().putString(KEY_ACTIVE, provider.id).commit()) { "无法保存网盘切换设置" }
        _state.value = provider
    }

    private companion object {
        const val PREFS_NAME = "cloud_provider_prefs"
        const val KEY_ACTIVE = "active_provider"
    }
}

/** 仅显示当前接入通道确实可创建、查询的离线任务。 */
val CloudProvider.supportsCloudOffline: Boolean
    get() = this == CloudProvider.CLOUD123 || this == CloudProvider.GUANGYA || this == CloudProvider.PAN115 || this == CloudProvider.PIKPAK
