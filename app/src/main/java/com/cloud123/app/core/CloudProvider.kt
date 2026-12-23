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
    PAN115("pan115", "115网盘", "115");

    companion object {
        fun fromId(raw: String?): CloudProvider =
            entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: CLOUD123
    }
}

/** 校验云端文件/目录 ID：123 云盘与 115 网盘为正整数（root="0"），光鸭云盘为非空安全字符串（root="0" 对应接口 ""）。 */
internal fun validCloudFileId(
    id: String,
    provider: CloudProvider = CloudProvider.CLOUD123,
    rootAllowed: Boolean = false,
): Boolean = when (provider) {
    CloudProvider.CLOUD123, CloudProvider.PAN115 ->
        id.toLongOrNull()?.let { (it > 0L || (rootAllowed && it == 0L)) && id == it.toString() } == true
    CloudProvider.GUANGYA ->
        (rootAllowed && id == "0") ||
            (id.isNotBlank() && id != "*" && id != "." && id != ".." && !id.contains('/') && !id.contains('\\'))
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
