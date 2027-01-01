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
    private val scoped = setOf("pan115_local_groups", "search_history", "local_library", "cloud123_playback", "cloud123_organize_prefs",
        "cloud123_organize_records", "cloud123_rename_presets", "cloud123_browser", "cloud123_media_library", "folder_sizes",
        "cloud123_uploads", "cloud123_managed_downloads", "cloud123_downloads", "cloud123_music", "cloud123_zy",
        "cloud123_mount_create_pending", "cloud123_archive_uncompress_pending", "cloud123_shared_save_pending",
        "cloud123_offline_submit_pending")
    private val portableLegacy = scoped - setOf(
        "pan115_local_groups", // 仅在 115 老乡页确认归属
        "cloud123_uploads", "cloud123_managed_downloads",
        "cloud123_mount_create_pending", "cloud123_archive_uncompress_pending", "cloud123_shared_save_pending",
        "cloud123_offline_submit_pending",
    )
    @Volatile var namespace: String = "guest"
        private set
    @Volatile var provider: CloudProvider = CloudProvider.CLOUD123
        private set
    private const val REGISTRY = "cloud123_account_storage"
    private const val VERIFIED_SESSION_VERSION = 2
    private const val VERIFIED_SESSION_VERSION_KEY = "verified_session_version"
    private const val VERIFIED_SESSION_FINGERPRINT_KEY = "verified_session_fingerprint"
    private const val VERIFIED_SESSION_UID_KEY = "verified_session_uid"
    private const val VERIFIED_SESSION_RAW_UID_KEY = "verified_session_raw_uid"
    private const val VERIFIED_SESSION_AT_KEY = "verified_session_at"
    private const val VERIFIED_SESSION_EXPIRY_KEY = "verified_session_expiry"

    private fun prefixFor(provider: CloudProvider): String =
        if (provider == CloudProvider.CLOUD123) "" else "${provider.id}_"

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

    private fun verification(registry: SharedPreferences, provider: CloudProvider = CloudProvider.CLOUD123): VerifiedAccountBinding? {
        val prefix = prefixFor(provider)
        if (registry.getInt("${prefix}$VERIFIED_SESSION_VERSION_KEY", 0) != VERIFIED_SESSION_VERSION) return null
        val uid = registry.getLong("${prefix}$VERIFIED_SESSION_UID_KEY", 0L)
        val rawUid = registry.getString("${prefix}$VERIFIED_SESSION_RAW_UID_KEY", null).orEmpty()
        return VerifiedAccountBinding(
            fingerprint = registry.getString("${prefix}$VERIFIED_SESSION_FINGERPRINT_KEY", "").orEmpty(),
            uid = uid,
            verifiedAt = registry.getLong("${prefix}$VERIFIED_SESSION_AT_KEY", 0L),
            expiresAt = registry.getLong("${prefix}$VERIFIED_SESSION_EXPIRY_KEY", 0L),
            rawUid = rawUid.ifBlank { if (uid > 0) uid.toString() else "" },
            provider = provider,
        )
    }

    /** Same valid session AND a fully initialized partition are required to skip the online gate. */
    @Synchronized fun cachedVerifiedUid(context: Context, session: Session): Long? =
        cachedVerifiedUid(context, CloudProvider.CLOUD123, session)?.toLongOrNull()

    @Synchronized fun cachedVerifiedUid(context: Context, provider: CloudProvider, session: Session): String? {
        val registry = context.applicationContext.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        val binding = verification(registry, provider)?.takeIf { it.matches(session) } ?: return null
        val uid = binding.stableUid
        if (uid.isBlank()) return null
        val account = AccountStorageKeys.namespace(provider, uid)
        return uid.takeIf { registry.getBoolean("ready:$account", false) }
    }

    /** Logged-out state must not keep default reads pointed at the previous account partition. */
    @Synchronized fun resetToGuest() = synchronized(MediaLibraryStore.FILE_LOCK) {
        namespace = "guest"
        provider = CloudProvider.CLOUD123
        MediaLibraryStore.externalWrite()
    }

    /** Call only after the server UID has been checked and its local partition activated. */
    @Synchronized fun rememberVerifiedSession(context: Context, session: Session, uid: Long, checkSession: () -> Unit): Boolean =
        rememberVerifiedSession(context, CloudProvider.CLOUD123, session, uid.toString(), checkSession)

    @Synchronized fun rememberVerifiedSession(
        context: Context,
        provider: CloudProvider,
        session: Session,
        rawUid: String,
        checkSession: () -> Unit,
    ): Boolean {
        checkSession()
        val binding = VerifiedAccountBinding.verified(provider, session, rawUid)
        val account = AccountStorageKeys.namespace(provider, rawUid)
        val registry = context.applicationContext.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        if (!registry.getBoolean("ready:$account", false)) return false
        val prefix = prefixFor(provider)
        val editor = registry.edit()
            .putInt("${prefix}$VERIFIED_SESSION_VERSION_KEY", VERIFIED_SESSION_VERSION)
            .putString("${prefix}$VERIFIED_SESSION_FINGERPRINT_KEY", binding.fingerprint)
            .putLong("${prefix}$VERIFIED_SESSION_UID_KEY", binding.uid)
            .putLong("${prefix}$VERIFIED_SESSION_AT_KEY", binding.verifiedAt)
            .putLong("${prefix}$VERIFIED_SESSION_EXPIRY_KEY", binding.expiresAt)
        if (provider != CloudProvider.CLOUD123) {
            editor.putString("${prefix}$VERIFIED_SESSION_RAW_UID_KEY", rawUid)
        }
        return editor.commit()
    }

    /** Switch the active partition only when it was fully initialized previously. */
    @Synchronized fun activateCached(context: Context, session: Session, uid: Long, checkSession: () -> Unit): Boolean =
        activateCached(context, CloudProvider.CLOUD123, session, uid.toString(), checkSession)

    @Synchronized fun activateCached(
        context: Context,
        provider: CloudProvider,
        session: Session,
        rawUid: String,
        checkSession: () -> Unit,
    ): Boolean = synchronized(MediaLibraryStore.FILE_LOCK) {
        checkSession()
        if (cachedVerifiedUid(context, provider, session) != rawUid) return@synchronized false
        val account = AccountStorageKeys.namespace(provider, rawUid)
        checkSession()
        this.provider = provider
        namespace = account
        MediaLibraryStore.externalWrite()
        true
    }

    /** Clear only a cache owned by this token, so a stale request cannot erase a newer session. */
    @Synchronized fun invalidateVerifiedSession(context: Context, session: Session): Boolean =
        invalidateVerifiedSession(context, CloudProvider.CLOUD123, session)

    @Synchronized fun invalidateVerifiedSession(context: Context, provider: CloudProvider, session: Session): Boolean {
        val registry = context.applicationContext.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        val prefix = prefixFor(provider)
        if (registry.getString("${prefix}$VERIFIED_SESSION_FINGERPRINT_KEY", null) != AccountStorageKeys.sessionFingerprint(provider, session)) {
            return false
        }
        return clearVerification(registry, provider)
    }

    /** Called by an application-lifetime auth observer, also after the gate has been disposed. */
    @Synchronized fun discardUnmatchedVerification(context: Context, currentSession: () -> Session?) =
        discardUnmatchedVerification(context, CloudProvider.CLOUD123, currentSession)

    @Synchronized fun discardUnmatchedVerification(context: Context, provider: CloudProvider, currentSession: () -> Session?) {
        val registry = context.applicationContext.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        val binding = verification(registry, provider)
        val session = currentSession()
        if (session == null || binding == null || !binding.matches(session)) clearVerification(registry, provider)
    }

    private fun clearVerification(registry: SharedPreferences, provider: CloudProvider): Boolean {
        val prefix = prefixFor(provider)
        return registry.edit()
            .remove("${prefix}$VERIFIED_SESSION_VERSION_KEY")
            .remove("${prefix}$VERIFIED_SESSION_FINGERPRINT_KEY")
            .remove("${prefix}$VERIFIED_SESSION_UID_KEY")
            .remove("${prefix}$VERIFIED_SESSION_RAW_UID_KEY")
            .remove("${prefix}$VERIFIED_SESSION_AT_KEY")
            .remove("${prefix}$VERIFIED_SESSION_EXPIRY_KEY")
            .commit()
    }
    fun needsLegacyDecision(context: Context, uid: Long): Boolean =
        needsLegacyDecision(context, CloudProvider.CLOUD123, uid.toString())

    fun needsLegacyDecision(context: Context, provider: CloudProvider, rawUid: String): Boolean {
        if (provider != CloudProvider.CLOUD123) return false
        val key = AccountStorageKeys.namespace(provider, rawUid)
        val registry = context.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        if (registry.getBoolean("ready:$key", false) || !registry.getString("legacy_owner", "").isNullOrBlank()) return false
        return portableLegacy.any { context.getSharedPreferences(it, Context.MODE_PRIVATE).all.isNotEmpty() } ||
            File(context.filesDir, "media_library.json").exists() || File(context.filesDir, "media_library.json.bak").exists()
    }
    /** 当前账号尚未开放UI，复制失败可重试；这是可捕获异常下的初始化，不是跨存储原子迁移。 */
    @Synchronized fun activate(context: Context, uid: Long, importLegacy: Boolean = false, checkSession: () -> Unit = {}) =
        activate(context, CloudProvider.CLOUD123, uid.toString(), importLegacy, checkSession)

    @Synchronized fun activate(
        context: Context,
        provider: CloudProvider,
        rawUid: String,
        importLegacy: Boolean = false,
        checkSession: () -> Unit = {},
    ) = synchronized(MediaLibraryStore.FILE_LOCK) {
        checkSession()
        val key = AccountStorageKeys.namespace(provider, rawUid)
        val registry = context.applicationContext.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        val ready = registry.getBoolean("ready:$key", false)
        val shouldImport = importLegacy && provider == CloudProvider.CLOUD123
        if (!ready && !shouldImport) {
            // 上次初始化复制失败后改选空库时，清除未启用分区的半份副本；旧原件不动。
            for (name in scoped) check(preferences(context, name, key).edit().clear().commit()) { "独立空库初始化失败，旧数据原件保留" }
            AtomicFile(mediaLibraryFile(context, key)).delete()
        }
        if (!ready && shouldImport) {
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
        if (!ready && shouldImport) editor.putString("legacy_owner", key)
        check(editor.commit()) { "账号本地库初始化记录保存失败" }
        checkSession()
        this.provider = provider
        namespace = key
        MediaLibraryStore.externalWrite()
    }

    /** 列出本机所有已初始化的账号分区（供多账号全量备份使用）。 */
    @Synchronized fun readyAccounts(context: Context): List<String> {
        val registry = context.applicationContext.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        return registry.all.entries
            .filter { (key, value) -> key.startsWith("ready:") && value == true }
            .map { (key, _) -> key.removePrefix("ready:") }
            .filter { it.matches(NAMESPACE_HEX) }
            .distinct()
            .sorted()
    }

    /** 标记指定命名空间分区已完成初始化（还原多账号备份时使用）。 */
    @Synchronized fun markAccountReady(context: Context, account: String) {
        require(account.matches(NAMESPACE_HEX)) { "账号分区标识无效" }
        val registry = context.applicationContext.getSharedPreferences(REGISTRY, Context.MODE_PRIVATE)
        if (!registry.getBoolean("ready:$account", false)) {
            check(registry.edit().putBoolean("ready:$account", true).commit()) { "无法登记已还原账号分区" }
        }
    }

    internal val NAMESPACE_HEX = Regex("^[0-9a-f]{64}$")
}
