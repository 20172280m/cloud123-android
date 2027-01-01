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

/** 光影阁转存目标模式：单目录默认转存，或一次同时转存到两个 123 云盘目录。 */
enum class LumenTransferMode(val id: String, val label: String) {
    SINGLE("single", "单目录"),
    DUAL("dual", "双目录");

    companion object {
        fun fromId(raw: String?): LumenTransferMode =
            entries.firstOrNull { it.id == raw } ?: SINGLE
    }
}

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
    private const val KEY_GUEST_TOKEN = "guest_token_v1"
    private const val KEY_GUEST_EXPIRES = "guest_expires_v1"
    private const val KEY_ALIAS = "lumen_credential_alias_v1"
    private const val KEY_TARGET_FOLDER_ID = "target_folder_id"
    private const val KEY_TARGET_FOLDER_NAME = "target_folder_name"
    private const val KEY_TRANSFER_MODE = "transfer_mode"
    private const val KEY_TARGET_FOLDER_COUNT = "target_folder_count"
    private const val KEY_SECONDARY_FOLDER_ID = "secondary_target_folder_id"
    private const val KEY_SECONDARY_FOLDER_NAME = "secondary_target_folder_name"

    const val MIN_TARGET_FOLDER_COUNT = 1
    const val MAX_TARGET_FOLDER_COUNT = 5

    private lateinit var prefs: SharedPreferences

    var revision by mutableIntStateOf(0)
        private set

    /** 仅在站点地址、访问口令或登录态变更时自增，便于主列表响应式刷新而不受转存目录切换干扰。 */
    var authRevision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    private fun prefsOrNull(): SharedPreferences? = if (::prefs.isInitialized) prefs else null

    internal fun notifyRestore() {
        revision += 1
        authRevision += 1
    }

    fun loadBaseUrl(): String =
        normalizeBaseUrl(prefsOrNull()?.getString(KEY_BASE_URL, DEFAULT_BASE_URL).orEmpty())

    fun saveBaseUrl(raw: String) {
        val clean = normalizeBaseUrl(raw)
        prefsOrNull()?.edit()?.putString(KEY_BASE_URL, clean)?.apply()
        revision += 1
        authRevision += 1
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

    fun loadTransferMode(): LumenTransferMode =
        if (loadTargetFolderCount() >= 2) LumenTransferMode.DUAL else LumenTransferMode.SINGLE

    fun saveTransferMode(mode: LumenTransferMode) {
        val nextCount = when (mode) {
            LumenTransferMode.SINGLE -> 1
            LumenTransferMode.DUAL -> loadTargetFolderCount().coerceAtLeast(2)
        }
        saveTargetFolderCount(nextCount)
    }

    /** 默认同时转存的 123 云盘文件夹数量（1~5，默认 1）。 */
    fun loadTargetFolderCount(): Int {
        val p = prefsOrNull() ?: return MIN_TARGET_FOLDER_COUNT
        if (p.contains(KEY_TARGET_FOLDER_COUNT)) {
            return p.getInt(KEY_TARGET_FOLDER_COUNT, MIN_TARGET_FOLDER_COUNT)
                .coerceIn(MIN_TARGET_FOLDER_COUNT, MAX_TARGET_FOLDER_COUNT)
        }
        val legacyMode = LumenTransferMode.fromId(p.getString(KEY_TRANSFER_MODE, LumenTransferMode.SINGLE.id))
        return if (legacyMode == LumenTransferMode.DUAL) 2 else 1
    }

    fun saveTargetFolderCount(count: Int) {
        val safe = count.coerceIn(MIN_TARGET_FOLDER_COUNT, MAX_TARGET_FOLDER_COUNT)
        val mode = if (safe >= 2) LumenTransferMode.DUAL else LumenTransferMode.SINGLE
        prefsOrNull()?.edit()
            ?.putInt(KEY_TARGET_FOLDER_COUNT, safe)
            ?.putString(KEY_TRANSFER_MODE, mode.id)
            ?.apply()
        revision += 1
    }

    private fun slotKeys(slotIndex: Int): Pair<String, String> = when (slotIndex) {
        0 -> KEY_TARGET_FOLDER_ID to KEY_TARGET_FOLDER_NAME
        1 -> KEY_SECONDARY_FOLDER_ID to KEY_SECONDARY_FOLDER_NAME
        else -> "target_folder_id_$slotIndex" to "target_folder_name_$slotIndex"
    }

    fun loadTargetFolderAt(slotIndex: Int): Pair<String, String>? {
        if (slotIndex == 0) return loadTargetFolder()
        if (slotIndex !in 1 until MAX_TARGET_FOLDER_COUNT) return null
        val p = prefsOrNull() ?: return null
        val (idKey, nameKey) = slotKeys(slotIndex)
        val id = p.getString(idKey, "").orEmpty().trim()
        if (id.isEmpty()) return null
        val name = p.getString(nameKey, "").orEmpty().ifBlank {
            if (id == "0") "全部文件" else "目录 $id"
        }
        return id to name
    }

    fun loadTargetFolderSlots(count: Int = loadTargetFolderCount()): List<Pair<String, String>?> {
        val safe = count.coerceIn(MIN_TARGET_FOLDER_COUNT, MAX_TARGET_FOLDER_COUNT)
        return List(safe) { idx -> loadTargetFolderAt(idx) }
    }

    fun saveTargetFolderAt(slotIndex: Int, id: String, name: String) {
        if (slotIndex !in 0 until MAX_TARGET_FOLDER_COUNT) return
        if (slotIndex == 0) {
            saveTargetFolder(id, name)
            return
        }
        val cleanId = id.trim().toLongOrNull()?.takeIf { it >= 0 }?.toString() ?: "0"
        val cleanName = name.trim().ifBlank { if (cleanId == "0") "全部文件" else "目录 $cleanId" }
        val (idKey, nameKey) = slotKeys(slotIndex)
        prefsOrNull()?.edit()
            ?.putString(idKey, cleanId)
            ?.putString(nameKey, cleanName)
            ?.apply()
        revision += 1
    }

    fun clearTargetFolderAt(slotIndex: Int) {
        if (slotIndex !in 1 until MAX_TARGET_FOLDER_COUNT) return
        val (idKey, nameKey) = slotKeys(slotIndex)
        prefsOrNull()?.edit()
            ?.remove(idKey)
            ?.remove(nameKey)
            ?.apply()
        revision += 1
    }

    fun loadSecondaryTargetFolder(): Pair<String, String>? = loadTargetFolderAt(1)

    fun saveSecondaryTargetFolder(id: String, name: String) = saveTargetFolderAt(1, id, name)

    fun clearSecondaryTargetFolder() = clearTargetFolderAt(1)

    fun hasCredentials(): Boolean =
        !loadPasscode().isNullOrBlank() || !loadCookie().isNullOrBlank() || isGuestSessionValid()

    fun isGuestMode(): Boolean =
        loadPasscode().isNullOrBlank() && loadCookie().isNullOrBlank() && isGuestSessionValid()

    fun isGuestSessionValid(nowSeconds: Long = System.currentTimeMillis() / 1000L): Boolean {
        val expires = loadGuestExpiresAt()
        if (expires <= nowSeconds) return false
        val token = loadGuestToken() ?: return false
        return token.startsWith("g1.") && token.length > 3 && token.all { it.code in 33..126 }
    }

    fun loadGuestToken(): String? {
        val enc = prefsOrNull()?.getString(KEY_GUEST_TOKEN, "").orEmpty()
        if (enc.isBlank()) return null
        return runCatching { decrypt(enc) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun loadGuestExpiresAt(): Long = prefsOrNull()?.getLong(KEY_GUEST_EXPIRES, 0L) ?: 0L

    fun saveGuestSession(token: String, expiresAtSeconds: Long): Boolean {
        val p = prefsOrNull() ?: return false
        val clean = token.trim()
        if (clean.isBlank() || expiresAtSeconds <= System.currentTimeMillis() / 1000L) return false
        return runCatching {
            p.edit()
                .remove(KEY_PASSCODE)
                .remove(KEY_COOKIE)
                .putString(KEY_GUEST_TOKEN, encrypt(clean))
                .putLong(KEY_GUEST_EXPIRES, expiresAtSeconds)
                .apply()
            revision += 1
            authRevision += 1
            true
        }.getOrDefault(false)
    }

    fun clearGuestSession() {
        val p = prefsOrNull() ?: return
        if (!p.contains(KEY_GUEST_TOKEN) && !p.contains(KEY_GUEST_EXPIRES)) return
        p.edit().remove(KEY_GUEST_TOKEN).remove(KEY_GUEST_EXPIRES).apply()
        revision += 1
        authRevision += 1
    }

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
                .remove(KEY_GUEST_TOKEN)
                .remove(KEY_GUEST_EXPIRES)
            if (!passcode.isNullOrBlank()) {
                editor.putString(KEY_PASSCODE, encrypt(passcode.trim()))
            }
            if (!cookie.isNullOrBlank()) {
                editor.putString(KEY_COOKIE, encrypt(cookie.trim()))
            }
            editor.apply()
            revision += 1
            authRevision += 1
            true
        }.getOrDefault(false)
    }

    fun clearCookie() {
        prefsOrNull()?.edit()?.remove(KEY_COOKIE)?.apply()
        revision += 1
        authRevision += 1
    }

    fun clearAll() {
        prefsOrNull()?.edit()
            ?.remove(KEY_PASSCODE)
            ?.remove(KEY_COOKIE)
            ?.remove(KEY_GUEST_TOKEN)
            ?.remove(KEY_GUEST_EXPIRES)
            ?.apply()
        revision += 1
        authRevision += 1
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
