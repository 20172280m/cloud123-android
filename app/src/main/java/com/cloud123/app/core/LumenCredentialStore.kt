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

/**
 * 光影阁（LUMEN）本机凭证与站点地址存储：
 * - 访问口令与会话 Cookie 均经 AndroidKeyStore AES-GCM 加密后再落盘；
 * - 仅用于请求用户指定的光影阁站点，绝不硬编码或上传至第三方。
 */
object LumenCredentialStore {
    const val DEFAULT_BASE_URL = "https://lumen.wg4k.com"

    private const val PREFS = "cloud123_lumen_credentials"
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_PASSCODE = "passcode_v1"
    private const val KEY_COOKIE = "cookie_v1"
    private const val KEY_ALIAS = "lumen_credential_alias_v1"
    private const val KEY_TARGET_FOLDER_ID = "target_folder_id"
    private const val KEY_TARGET_FOLDER_NAME = "target_folder_name"

    private lateinit var prefs: SharedPreferences

    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    private fun prefsOrNull(): SharedPreferences? = if (::prefs.isInitialized) prefs else null

    fun loadBaseUrl(): String =
        normalizeBaseUrl(prefsOrNull()?.getString(KEY_BASE_URL, DEFAULT_BASE_URL).orEmpty())

    fun saveBaseUrl(raw: String) {
        val clean = normalizeBaseUrl(raw)
        prefsOrNull()?.edit()?.putString(KEY_BASE_URL, clean)?.apply()
        revision += 1
    }

    fun loadTargetFolder(): Pair<String, String> {
        val p = prefsOrNull() ?: return "0" to "全部文件"
        val id = p.getString(KEY_TARGET_FOLDER_ID, "0").orEmpty().ifBlank { "0" }
        val name = p.getString(KEY_TARGET_FOLDER_NAME, "全部文件").orEmpty().ifBlank {
            if (id == "0") "全部文件" else "目录 $id"
        }
        return id to name
    }

    fun saveTargetFolder(id: String, name: String) {
        val cleanId = id.trim().toLongOrNull()?.takeIf { it >= 0 }?.toString() ?: "0"
        val cleanName = name.trim().ifBlank { if (cleanId == "0") "全部文件" else "目录 $cleanId" }
        prefsOrNull()?.edit()
            ?.putString(KEY_TARGET_FOLDER_ID, cleanId)
            ?.putString(KEY_TARGET_FOLDER_NAME, cleanName)
            ?.apply()
        revision += 1
    }

    fun hasCredentials(): Boolean =
        !loadPasscode().isNullOrBlank() || !loadCookie().isNullOrBlank()

    fun loadPasscode(): String? {
        val enc = prefsOrNull()?.getString(KEY_PASSCODE, "").orEmpty()
        if (enc.isBlank()) return null
        return runCatching { decrypt(enc) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun loadCookie(): String? {
        val enc = prefsOrNull()?.getString(KEY_COOKIE, "").orEmpty()
        if (enc.isBlank()) return null
        return runCatching { decrypt(enc) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun saveSession(passcode: String?, cookie: String?): Boolean {
        val p = prefsOrNull() ?: return false
        return runCatching {
            val editor = p.edit()
            if (!passcode.isNullOrBlank()) {
                editor.putString(KEY_PASSCODE, encrypt(passcode.trim()))
            }
            if (!cookie.isNullOrBlank()) {
                editor.putString(KEY_COOKIE, encrypt(cookie.trim()))
            }
            editor.apply()
            revision += 1
            true
        }.getOrDefault(false)
    }

    fun clearCookie() {
        prefsOrNull()?.edit()?.remove(KEY_COOKIE)?.apply()
        revision += 1
    }

    fun clearAll() {
        prefsOrNull()?.edit()?.remove(KEY_PASSCODE)?.remove(KEY_COOKIE)?.apply()
        revision += 1
    }

    internal fun normalizeBaseUrl(raw: String): String {
        val cleaned = raw.trim().trimEnd('/')
        if (cleaned.startsWith("http://", ignoreCase = true) || cleaned.startsWith("https://", ignoreCase = true)) {
            return cleaned
        }
        return if (cleaned.isEmpty()) DEFAULT_BASE_URL else "https://$cleaned"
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
