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
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class EmbyAuthMode(val id: String, val label: String) {
    API_KEY("api_key", "API 密钥"),
    PASSWORD("password", "账号密码");

    companion object {
        fun fromId(raw: String?): EmbyAuthMode =
            entries.firstOrNull { it.id.equals(raw, ignoreCase = true) } ?: API_KEY
    }
}

data class EmbySavedConfig(
    val serverUrl: String,
    val authMode: EmbyAuthMode,
    val token: String,
    val username: String = "",
    val userId: String = "",
    val serverName: String = "",
    val serverVersion: String = "",
    val deviceId: String = "",
    val selectedLibraryIds: Set<String> = emptySet(),
)

data class EmbySyncMeta(
    val lastSyncAtMs: Long = 0L,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
) {
    val totalCount: Int get() = movieCount + seriesCount
}

/**
 * Emby 单服务器本机配置与凭据存储：
 * - API 密钥或账号登录换取的 AccessToken 均经 AndroidKeyStore AES-GCM-256 加密后落盘；
 * - 不保存明文密码，账号密码模式下仅保存交换得到的 AccessToken 与用户名。
 */
object EmbyCredentialStore {
    private const val PREFS = "cloud123_emby_credentials"
    private const val KEY_SERVER_URL = "server_url"
    private const val KEY_AUTH_MODE = "auth_mode"
    private const val KEY_USERNAME = "username"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_SERVER_NAME = "server_name"
    private const val KEY_SERVER_VERSION = "server_version"
    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_TOKEN = "token_v1"
    private const val KEY_LAST_SYNC_AT = "last_sync_at"
    private const val KEY_MOVIE_COUNT = "movie_count"
    private const val KEY_SERIES_COUNT = "series_count"
    private const val KEY_SELECTED_LIBRARY_IDS = "selected_library_ids"
    private const val KEY_ALIAS = "emby_credential_alias_v1"

    private lateinit var prefs: SharedPreferences

    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    private fun prefsOrNull(): SharedPreferences? = if (::prefs.isInitialized) prefs else null

    fun isConfigured(): Boolean = loadConfig() != null

    fun loadServerUrl(): String =
        prefsOrNull()?.getString(KEY_SERVER_URL, "").orEmpty().trim()

    fun loadAuthMode(): EmbyAuthMode =
        EmbyAuthMode.fromId(prefsOrNull()?.getString(KEY_AUTH_MODE, EmbyAuthMode.API_KEY.id))

    fun loadUsername(): String =
        prefsOrNull()?.getString(KEY_USERNAME, "").orEmpty()

    fun loadUserId(): String =
        prefsOrNull()?.getString(KEY_USER_ID, "").orEmpty()

    fun loadServerName(): String =
        prefsOrNull()?.getString(KEY_SERVER_NAME, "").orEmpty()

    fun loadServerVersion(): String =
        prefsOrNull()?.getString(KEY_SERVER_VERSION, "").orEmpty()

    fun loadDeviceId(): String {
        val p = prefsOrNull() ?: return "cloud123-android"
        val existing = p.getString(KEY_DEVICE_ID, "").orEmpty()
        if (existing.isNotBlank()) return existing
        val created = "cloud123-" + UUID.randomUUID().toString().replace("-", "").take(16)
        p.edit().putString(KEY_DEVICE_ID, created).apply()
        return created
    }

    fun loadToken(): String? {
        val enc = prefsOrNull()?.getString(KEY_TOKEN, "").orEmpty()
        if (enc.isBlank()) return null
        return runCatching { decrypt(enc) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun loadSelectedLibraryIds(): Set<String> {
        val raw = prefsOrNull()?.getString(KEY_SELECTED_LIBRARY_IDS, "").orEmpty()
        return parseLibraryIds(raw)
    }

    fun saveSelectedLibraryIds(ids: Set<String>) {
        prefsOrNull()?.edit()
            ?.putString(KEY_SELECTED_LIBRARY_IDS, encodeLibraryIds(ids))
            ?.apply()
        revision += 1
    }

    fun loadConfig(): EmbySavedConfig? {
        val url = loadServerUrl()
        val token = loadToken()
        if (url.isBlank() || token.isNullOrBlank()) return null
        return EmbySavedConfig(
            serverUrl = url,
            authMode = loadAuthMode(),
            token = token,
            username = loadUsername(),
            userId = loadUserId(),
            serverName = loadServerName(),
            serverVersion = loadServerVersion(),
            deviceId = loadDeviceId(),
            selectedLibraryIds = loadSelectedLibraryIds(),
        )
    }

    fun loadSyncMeta(): EmbySyncMeta {
        val p = prefsOrNull() ?: return EmbySyncMeta()
        return EmbySyncMeta(
            lastSyncAtMs = p.getLong(KEY_LAST_SYNC_AT, 0L),
            movieCount = p.getInt(KEY_MOVIE_COUNT, 0),
            seriesCount = p.getInt(KEY_SERIES_COUNT, 0),
        )
    }

    fun saveConnection(
        serverUrl: String,
        authMode: EmbyAuthMode,
        token: String,
        username: String = "",
        userId: String = "",
        serverName: String = "",
        serverVersion: String = "",
    ): Boolean {
        val p = prefsOrNull() ?: return false
        val cleanUrl = normalizeServerUrl(serverUrl)
        val cleanToken = token.trim()
        if (cleanUrl.isBlank() || cleanToken.isBlank()) return false
        val previousUrl = normalizeServerUrl(loadServerUrl())
        return runCatching {
            val editor = p.edit()
                .putString(KEY_SERVER_URL, cleanUrl)
                .putString(KEY_AUTH_MODE, authMode.id)
                .putString(KEY_USERNAME, username.trim())
                .putString(KEY_USER_ID, userId.trim())
                .putString(KEY_SERVER_NAME, serverName.trim())
                .putString(KEY_SERVER_VERSION, serverVersion.trim())
                .putString(KEY_TOKEN, encrypt(cleanToken))
            if (previousUrl.isNotBlank() && !previousUrl.equals(cleanUrl, ignoreCase = true)) {
                editor.remove(KEY_SELECTED_LIBRARY_IDS)
            }
            editor.apply()
            revision += 1
            true
        }.getOrDefault(false)
    }

    fun updateSyncMeta(lastSyncAtMs: Long, movieCount: Int, seriesCount: Int) {
        prefsOrNull()?.edit()
            ?.putLong(KEY_LAST_SYNC_AT, lastSyncAtMs)
            ?.putInt(KEY_MOVIE_COUNT, movieCount.coerceAtLeast(0))
            ?.putInt(KEY_SERIES_COUNT, seriesCount.coerceAtLeast(0))
            ?.apply()
        revision += 1
    }

    fun clearAll() {
        prefsOrNull()?.edit()
            ?.remove(KEY_SERVER_URL)
            ?.remove(KEY_AUTH_MODE)
            ?.remove(KEY_USERNAME)
            ?.remove(KEY_USER_ID)
            ?.remove(KEY_SERVER_NAME)
            ?.remove(KEY_SERVER_VERSION)
            ?.remove(KEY_TOKEN)
            ?.remove(KEY_LAST_SYNC_AT)
            ?.remove(KEY_MOVIE_COUNT)
            ?.remove(KEY_SERIES_COUNT)
            ?.remove(KEY_SELECTED_LIBRARY_IDS)
            ?.apply()
        revision += 1
    }

    internal fun parseLibraryIds(raw: String): Set<String> =
        raw.split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toCollection(LinkedHashSet())

    internal fun encodeLibraryIds(ids: Set<String>): String =
        ids.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .joinToString(",")

    private val lanHostRegex = Regex(
        """^(?:localhost|127\.\d+\.\d+\.\d+|10\.\d+\.\d+\.\d+|192\.168\.\d+\.\d+|172\.(?:1[6-9]|2\d|3[01])\.\d+\.\d+)(?::\d+)?(?:/.*)?$""",
        RegexOption.IGNORE_CASE,
    )
    private val hostWithPortRegex = Regex("""^[^/]+:\d+(?:/.*)?$""")

    /** 规范化 Emby 服务器地址：保留显式协议与子路径，去掉末尾斜杠；内网 IP/带端口地址默认补 http://，公网域名默认补 https://。 */
    internal fun normalizeServerUrl(raw: String): String {
        val cleaned = raw.trim().trimEnd('/')
        if (cleaned.isEmpty()) return ""
        if (cleaned.startsWith("http://", ignoreCase = true) || cleaned.startsWith("https://", ignoreCase = true)) {
            return cleaned
        }
        val scheme = if (lanHostRegex.matches(cleaned) || hostWithPortRegex.matches(cleaned)) {
            "http://"
        } else {
            "https://"
        }
        return "$scheme$cleaned"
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
