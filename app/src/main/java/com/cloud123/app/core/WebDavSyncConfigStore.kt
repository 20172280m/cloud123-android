package com.cloud123.app.core

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class WebDavSyncMode(val id: String, val label: String) {
    CLOUD123("cloud123", "123 云盘 WebDAV"),
    CUSTOM("custom", "自定义 WebDAV");

    companion object {
        fun fromId(raw: String?): WebDavSyncMode =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: CUSTOM
    }
}

data class WebDavSyncConfig(
    val mode: WebDavSyncMode = WebDavSyncMode.CUSTOM,
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val remoteDir: String = DEFAULT_REMOTE_DIR,
    val cloud123AccountId: Long = 0L,
    val cloud123AppName: String = "",
    val cloud123FolderPath: String = "",
    val autoBackup: Boolean = false,
    val keepCount: Int = DEFAULT_KEEP_COUNT,
) {
    val isReady: Boolean
        get() = serverUrl.isNotBlank() && username.isNotBlank() && password.isNotBlank()

    val displayTitle: String
        get() = when {
            !isReady -> "未配置"
            mode == WebDavSyncMode.CLOUD123 ->
                "123 云盘 WebDAV" + if (cloud123AppName.isNotBlank()) " · $cloud123AppName" else ""
            else -> serverUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')
        }

    companion object {
        const val DEFAULT_REMOTE_DIR = "/云合备份"
        const val DEFAULT_KEEP_COUNT = 10
        val KEEP_COUNT_OPTIONS = listOf(5, 10, 20, 30)
    }
}

data class WebDavSyncMeta(
    val lastSyncAt: Long = 0L,
    val lastSyncStatus: String = "",
    val lastSyncError: String = "",
    val lastRestoreAt: Long = 0L,
)

/**
 * WebDAV 备份同步配置存储（独立 SharedPreferences，永不随备份 JSON 导出）：
 * 密码经 AndroidKeyStore AES-GCM-256 加密落盘，避免明文保存。
 */
object WebDavSyncConfigStore {
    const val PREFS = "yunhe_webdav_sync"
    private const val KEY_MODE = "mode"
    private const val KEY_SERVER_URL = "server_url"
    private const val KEY_USERNAME = "username"
    private const val KEY_PASSWORD = "password_v1"
    private const val KEY_REMOTE_DIR = "remote_dir"
    private const val KEY_CLOUD123_ID = "cloud123_account_id"
    private const val KEY_CLOUD123_APP = "cloud123_app_name"
    private const val KEY_CLOUD123_PATH = "cloud123_folder_path"
    private const val KEY_AUTO_BACKUP = "auto_backup"
    private const val KEY_KEEP_COUNT = "keep_count"
    private const val KEY_LAST_SYNC_AT = "last_sync_at"
    private const val KEY_LAST_SYNC_STATUS = "last_sync_status"
    private const val KEY_LAST_SYNC_ERROR = "last_sync_error"
    private const val KEY_LAST_RESTORE_AT = "last_restore_at"
    private const val KEY_ALIAS = "yunhe_webdav_sync_key_v1"

    private lateinit var prefs: SharedPreferences

    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    private fun storeOrNull(): SharedPreferences? = if (::prefs.isInitialized) prefs else null

    fun normalizeRemoteDir(raw: String): String {
        val clean = raw.trim().replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
        return if (clean.isEmpty()) "/" else "/" + clean.joinToString("/")
    }

    fun load(): WebDavSyncConfig? {
        val p = storeOrNull() ?: return null
        val server = p.getString(KEY_SERVER_URL, "").orEmpty().trim()
        val username = p.getString(KEY_USERNAME, "").orEmpty().trim()
        val enc = p.getString(KEY_PASSWORD, "").orEmpty()
        if (server.isEmpty() || username.isEmpty() || enc.isEmpty()) return null
        val password = runCatching { decrypt(enc) }.getOrNull().orEmpty()
        if (password.isEmpty()) return null
        return WebDavSyncConfig(
            mode = WebDavSyncMode.fromId(p.getString(KEY_MODE, WebDavSyncMode.CUSTOM.id)),
            serverUrl = EmbyCredentialStore.normalizeServerUrl(server),
            username = username,
            password = password,
            remoteDir = normalizeRemoteDir(p.getString(KEY_REMOTE_DIR, WebDavSyncConfig.DEFAULT_REMOTE_DIR).orEmpty()),
            cloud123AccountId = p.getLong(KEY_CLOUD123_ID, 0L),
            cloud123AppName = p.getString(KEY_CLOUD123_APP, "").orEmpty(),
            cloud123FolderPath = p.getString(KEY_CLOUD123_PATH, "").orEmpty(),
            autoBackup = p.getBoolean(KEY_AUTO_BACKUP, false),
            keepCount = p.getInt(KEY_KEEP_COUNT, WebDavSyncConfig.DEFAULT_KEEP_COUNT).coerceIn(3, 50),
        )
    }

    fun loadMeta(): WebDavSyncMeta {
        val p = storeOrNull() ?: return WebDavSyncMeta()
        return WebDavSyncMeta(
            lastSyncAt = p.getLong(KEY_LAST_SYNC_AT, 0L),
            lastSyncStatus = p.getString(KEY_LAST_SYNC_STATUS, "").orEmpty(),
            lastSyncError = p.getString(KEY_LAST_SYNC_ERROR, "").orEmpty(),
            lastRestoreAt = p.getLong(KEY_LAST_RESTORE_AT, 0L),
        )
    }

    fun save(config: WebDavSyncConfig) {
        val p = storeOrNull() ?: error("WebDavSyncConfigStore 尚未初始化")
        val normalizedUrl = EmbyCredentialStore.normalizeServerUrl(config.serverUrl)
        require(normalizedUrl.startsWith("http://", ignoreCase = true) || normalizedUrl.startsWith("https://", ignoreCase = true)) {
            "请输入有效的 WebDAV 服务器地址"
        }
        require(config.username.isNotBlank()) { "请输入 WebDAV 账号" }
        require(config.password.isNotBlank()) { "请输入 WebDAV 密码" }
        val normalizedDir = normalizeRemoteDir(config.remoteDir)
        val encrypted = encrypt(config.password)
        check(
            p.edit()
                .putString(KEY_MODE, config.mode.id)
                .putString(KEY_SERVER_URL, normalizedUrl)
                .putString(KEY_USERNAME, config.username.trim())
                .putString(KEY_PASSWORD, encrypted)
                .putString(KEY_REMOTE_DIR, normalizedDir)
                .putLong(KEY_CLOUD123_ID, config.cloud123AccountId)
                .putString(KEY_CLOUD123_APP, config.cloud123AppName.trim())
                .putString(KEY_CLOUD123_PATH, config.cloud123FolderPath.trim())
                .putBoolean(KEY_AUTO_BACKUP, config.autoBackup)
                .putInt(KEY_KEEP_COUNT, config.keepCount.coerceIn(3, 50))
                .putString(KEY_LAST_SYNC_ERROR, "")
                .commit(),
        ) { "WebDAV 配置保存失败，请检查设备存储" }
        revision += 1
    }

    fun updateSyncOptions(autoBackup: Boolean, keepCount: Int, remoteDir: String) {
        val p = storeOrNull() ?: return
        p.edit()
            .putBoolean(KEY_AUTO_BACKUP, autoBackup)
            .putInt(KEY_KEEP_COUNT, keepCount.coerceIn(3, 50))
            .putString(KEY_REMOTE_DIR, normalizeRemoteDir(remoteDir))
            .apply()
        revision += 1
    }

    fun recordSyncSuccess(status: String, at: Long = System.currentTimeMillis()) {
        val p = storeOrNull() ?: return
        p.edit()
            .putLong(KEY_LAST_SYNC_AT, at)
            .putString(KEY_LAST_SYNC_STATUS, status)
            .putString(KEY_LAST_SYNC_ERROR, "")
            .apply()
        revision += 1
    }

    fun recordSyncError(message: String) {
        val p = storeOrNull() ?: return
        p.edit()
            .putString(KEY_LAST_SYNC_ERROR, message.take(300))
            .apply()
        revision += 1
    }

    fun recordRestoreSuccess(at: Long = System.currentTimeMillis()) {
        val p = storeOrNull() ?: return
        p.edit().putLong(KEY_LAST_RESTORE_AT, at).apply()
        revision += 1
    }

    fun clear() {
        val p = storeOrNull() ?: return
        p.edit().clear().commit()
        revision += 1
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val body = Base64.encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        return "$iv:$body"
    }

    private fun decrypt(encoded: String): String? {
        val parts = encoded.split(':')
        if (parts.size != 2) return null
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val body = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(body), Charsets.UTF_8)
    }
}
