package com.cloud123.app.core

import android.content.Context
import com.cloud123.app.data.UploadConflictPolicy

/**
 * 按云盘数据源隔离的独立设置（不依赖当前是否已登录或激活），
 * 让「设置 → 123云盘 / 光鸭云盘单独设置」可随时查看并独立生效。
 */
object ProviderPrefs {
    private const val PREFS = "cloud_provider_individual_prefs"
    private const val KEY_UPLOAD_CONFLICT = "upload_conflict_policy"
    private const val KEY_GUANGYA_FLASH_UPLOAD = "guangya_flash_upload_enabled"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun scopedKey(provider: CloudProvider, key: String): String = "${provider.id}:$key"

    fun uploadConflictPolicy(context: Context, provider: CloudProvider = CloudProvider.CLOUD123): UploadConflictPolicy =
        uploadConflictPolicy(prefs(context), provider)

    internal fun uploadConflictPolicy(prefs: android.content.SharedPreferences, provider: CloudProvider = CloudProvider.CLOUD123): UploadConflictPolicy {
        val raw = prefs.getString(scopedKey(provider, KEY_UPLOAD_CONFLICT), null)
        return UploadConflictPolicy.entries.firstOrNull { it.name == raw } ?: UploadConflictPolicy.ASK
    }

    fun setUploadConflictPolicy(
        context: Context,
        provider: CloudProvider,
        policy: UploadConflictPolicy,
    ) = setUploadConflictPolicy(prefs(context), provider, policy)

    internal fun setUploadConflictPolicy(
        prefs: android.content.SharedPreferences,
        provider: CloudProvider,
        policy: UploadConflictPolicy,
    ) {
        check(
            prefs.edit()
                .putString(scopedKey(provider, KEY_UPLOAD_CONFLICT), policy.name)
                .commit(),
        ) { "无法保存${provider.displayName}上传策略" }
    }

    fun guangyaFlashUploadEnabled(context: Context): Boolean =
        guangyaFlashUploadEnabled(prefs(context))

    internal fun guangyaFlashUploadEnabled(prefs: android.content.SharedPreferences): Boolean =
        prefs.getBoolean(scopedKey(CloudProvider.GUANGYA, KEY_GUANGYA_FLASH_UPLOAD), true)

    fun setGuangyaFlashUploadEnabled(context: Context, enabled: Boolean) =
        setGuangyaFlashUploadEnabled(prefs(context), enabled)

    internal fun setGuangyaFlashUploadEnabled(prefs: android.content.SharedPreferences, enabled: Boolean) {
        check(
            prefs.edit()
                .putBoolean(scopedKey(CloudProvider.GUANGYA, KEY_GUANGYA_FLASH_UPLOAD), enabled)
                .commit(),
        ) { "无法保存光鸭秒传设置" }
    }
}
