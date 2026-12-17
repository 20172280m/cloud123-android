package com.cloud123.app.core

import android.content.Context
import android.content.SharedPreferences
import android.util.AtomicFile
import com.cloud123.app.data.BoundedInput
import com.cloud123.app.data.BackupValidation
import com.cloud123.app.data.MediaLibraryStore
import java.io.File

/** 云端fileId关联数据按已核验UID隔离；旧无归属库只经显式确认复制，绝不删原件。 */
internal object AccountStorage {
    private val scoped = setOf("search_history", "local_library", "cloud123_playback", "cloud123_organize_prefs",
        "cloud123_organize_records", "cloud123_rename_presets", "cloud123_browser", "cloud123_media_library", "folder_sizes",
        "cloud123_uploads", "cloud123_managed_downloads", "cloud123_downloads", "cloud123_music", "cloud123_zy",
        "cloud123_mount_create_pending", "cloud123_archive_uncompress_pending", "cloud123_shared_save_pending",
        "cloud123_offline_submit_pending")
    private val portableLegacy = scoped - setOf(
        "cloud123_uploads", "cloud123_managed_downloads",
        "cloud123_mount_create_pending", "cloud123_archive_uncompress_pending", "cloud123_shared_save_pending",
        "cloud123_offline_submit_pending",
    )
    @Volatile var namespace: String = "guest"
        private set
    private const val REGISTRY = "cloud123_account_storage"
    private const val VERIFIED_SESSION_VERSION = 2
    private const val VERIFIED_SESSION_VERSION_KEY = "verified_session_version"
    private const val VERIFIED_SESSION_FINGERPRINT_KEY = "verified_session_fingerprint"
    private const val VERIFIED_SESSION_UID_KEY = "verified_session_uid"
    private const val VERIFIED_SESSION_AT_KEY = "verified_session_at"
    private const val VERIFIED_SESSION_EXPIRY_KEY = "verified_session_expiry"
    fun preferences(context: Context, base: String, account: String = namespace): SharedPreferences =
        context.applicationContext.getSharedPreferences(if (base in scoped) AccountStorageKeys.preference(base, account) else base, Context.MODE_PRIVATE)
    fun mediaLibraryFile(context: Context, account: String = namespace): File {
        AccountStorageKeys.preference("cloud123_media_library", account)
        return File(File(context.applicationContext.filesDir, "accounts/$account").apply { mkdirs() }, "media_library.json")
    }
    fun downloadsRoot(context: Context, account: String = namespace): File {
        AccountStorageKeys.preference("cloud123_managed_downloads", account)
        return File(context.applicationContext.filesDir, "accounts/$account/download-parts").apply { mkdirs() }
    }
    fun musicScanFile(context: Context, account: String = namespace): File {
        AccountStorageKeys.preference("cloud123_music", account)
        return File(File(context.applicationContext.filesDir, "accounts/$account").apply { mkdirs() }, "music_scan.json")
    }
    fun audioTagCacheDir(context: Context, account: String = namespace): File {
        AccountStorageKeys.preference("cloud123_music", account)
        return File(context.applicationContext.filesDir, "accounts/$account/audio-tags").apply { mkdirs() }
    }

    private fun verification(registry: SharedPreferences): VerifiedAccountBinding? {
        if (registry.getInt(VERIFIED_SESSION_VERSION_KEY, 0) != VERIFIED_SESSION_VERSION) return null
        return VerifiedAccountBinding(
            registry.getString(VERIFIED_SESSION_FINGERPRINT_KEY, "").orEmpty(),
            registry.getLong(VERIFIED_SESSION_UID_KEY, 0L),
            registry.getLong(VERIFIED_SESSION_AT_KEY, 0L),
            registry.getLong(VERIFIED_SESSION_EXPIRY_KEY, 0L),
        )
    }

    /** Same valid session AND a fully initialized partition are required to skip the online gate. */
    @Synchronized fun cachedVerifiedUid(context: Context, session: Session): Long? {
        val registry = context.applicationContext.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        val binding = verification(registry)?.takeIf { it.matches(session) } ?: return null
        val account = AccountStorageKeys.namespace(binding.uid)
        return binding.uid.takeIf { registry.getBoolean("ready:$account", false) }
    }

    /** Logged-out state must not keep default reads pointed at the previous account partition. */
    @Synchronized fun resetToGuest() = synchronized(MediaLibraryStore.FILE_LOCK) {
        namespace = "guest"
        MediaLibraryStore.externalWrite()
    }

    /** Call only after the server UID has been checked and its local partition activated. */
    @Synchronized fun rememberVerifiedSession(context: Context, session: Session, uid: Long, checkSession: () -> Unit): Boolean {
        checkSession()
        val binding = VerifiedAccountBinding.verified(session, uid)
        val account = AccountStorageKeys.namespace(uid)
        val registry = context.applicationContext.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        if (!registry.getBoolean("ready:$account", false)) return false
        return registry.edit()
            .putInt(VERIFIED_SESSION_VERSION_KEY, VERIFIED_SESSION_VERSION)
            .putString(VERIFIED_SESSION_FINGERPRINT_KEY, binding.fingerprint)
            .putLong(VERIFIED_SESSION_UID_KEY, uid)
            .putLong(VERIFIED_SESSION_AT_KEY, binding.verifiedAt)
            .putLong(VERIFIED_SESSION_EXPIRY_KEY, binding.expiresAt)
            .commit()
    }

    /** Switch the active partition only when it was fully initialized previously. */
    @Synchronized fun activateCached(context: Context, session: Session, uid: Long, checkSession: () -> Unit): Boolean = synchronized(MediaLibraryStore.FILE_LOCK) {
        checkSession()
        if (cachedVerifiedUid(context, session) != uid) return@synchronized false
        val account = AccountStorageKeys.namespace(uid)
        checkSession()
        namespace = account
        MediaLibraryStore.externalWrite()
        true
    }

    /** Clear only a cache owned by this token, so a stale request cannot erase a newer session. */
    @Synchronized fun invalidateVerifiedSession(context: Context, session: Session): Boolean {
        val registry = context.applicationContext.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        if (registry.getString(VERIFIED_SESSION_FINGERPRINT_KEY, null) != AccountStorageKeys.sessionFingerprint(session)) return false
        return clearVerification(registry)
    }

    /** Called by an application-lifetime auth observer, also after the gate has been disposed. */
    @Synchronized fun discardUnmatchedVerification(context: Context, currentSession: () -> Session?) {
        val registry = context.applicationContext.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        val binding = verification(registry)
        val session = currentSession()
        if (session == null || binding == null || !binding.matches(session)) clearVerification(registry)
    }

    private fun clearVerification(registry: SharedPreferences): Boolean {
        return registry.edit()
            .remove(VERIFIED_SESSION_VERSION_KEY)
            .remove(VERIFIED_SESSION_FINGERPRINT_KEY)
            .remove(VERIFIED_SESSION_UID_KEY)
            .remove(VERIFIED_SESSION_AT_KEY)
            .remove(VERIFIED_SESSION_EXPIRY_KEY)
            .commit()
    }
    fun needsLegacyDecision(context: Context, uid: Long): Boolean {
        val key = AccountStorageKeys.namespace(uid)
        val registry = context.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        if (registry.getBoolean("ready:$key", false) || !registry.getString("legacy_owner", "").isNullOrBlank()) return false
        return portableLegacy.any { context.getSharedPreferences(it, Context.MODE_PRIVATE).all.isNotEmpty() } ||
            File(context.filesDir, "media_library.json").exists() || File(context.filesDir, "media_library.json.bak").exists()
    }
    /** 当前账号尚未开放UI，复制失败可重试；这是可捕获异常下的初始化，不是跨存储原子迁移。 */
    @Synchronized fun activate(context: Context, uid: Long, importLegacy: Boolean = false, checkSession: () -> Unit = {}) = synchronized(MediaLibraryStore.FILE_LOCK) {
        checkSession()
        val key = AccountStorageKeys.namespace(uid)
        val registry = context.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        val ready = registry.getBoolean("ready:$key", false)
        if (!ready && !importLegacy) {
            // 上次初始化复制失败后改选空库时，清除未启用分区的半份副本；旧原件不动。
            for (name in scoped) check(preferences(context, name, key).edit().clear().commit()) { "独立空库初始化失败，旧数据原件保留" }
            AtomicFile(mediaLibraryFile(context, key)).delete()
        }
        if (!ready && importLegacy) {
            require(registry.getString("legacy_owner", "").isNullOrBlank()) { "旧本机数据已关联其他账号，未重复接管" }
            for (name in portableLegacy) {
                val source = context.getSharedPreferences(name, Context.MODE_PRIVATE).all
                val editor = preferences(context, name, key).edit().clear()
                for ((field, value) in source) when (value) {
                    is String -> {
                        require(value.toByteArray(Charsets.UTF_8).size <= 32 * 1024 * 1024) { "旧本机数据超过32MiB上限：$name/$field" }
                        val portable = BackupValidation.portable(name, field, value)
                        editor.putString(field, portable as String)
                    }
                    is Boolean -> editor.putBoolean(field, value)
                    is Int -> editor.putInt(field, value)
                    is Long -> editor.putLong(field, value)
                    is Float -> editor.putFloat(field, value)
                    is Set<*> -> editor.putStringSet(field, value.map { it as String }.toSet())
                    else -> error("旧本机数据类型无效：$name/$field")
                }
                check(editor.commit()) { "旧本机数据复制失败，原件保留" }
            }
            val source = File(context.filesDir, "media_library.json")
            if (source.exists() || File(source.path + ".bak").exists()) {
                val bytes = AtomicFile(source).openRead().use { BoundedInput.read(it, 32L * 1024 * 1024) }
                val target = AtomicFile(mediaLibraryFile(context, key))
                val output = target.startWrite()
                try { output.write(bytes); target.finishWrite(output) }
                catch (error: Exception) { target.failWrite(output); throw error }
            }
        }
        val editor = registry.edit().putBoolean("ready:$key", true)
        if (!ready && importLegacy) editor.putString("legacy_owner", key)
        check(editor.commit()) { "账号本地库初始化记录保存失败" }
        checkSession()
        namespace = key
        MediaLibraryStore.externalWrite()
    }
}
