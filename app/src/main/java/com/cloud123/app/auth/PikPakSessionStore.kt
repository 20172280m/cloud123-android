package com.cloud123.app.auth

import android.content.Context
import com.cloud123.app.core.PikPakConfig
import com.cloud123.app.core.Session as AppSession
import io.github.nihildigit.pikpak.Session as SdkSession
import io.github.nihildigit.pikpak.SessionStore as SdkSessionStore
import io.github.nihildigit.pikpak.generateDeviceId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/** 持久化 PikPak 会话（不保存明文密码，仅保存 OAuth Session / DeviceId / 账号显示名）。 */
class PikPakSessionStore(context: Context) : SdkSessionStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val mutex = Mutex()

    fun ensureDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)?.trim().orEmpty()
        if (existing.isNotEmpty()) return existing
        val created = generateDeviceId()
        prefs.edit().putString(KEY_DEVICE_ID, created).commit()
        return created
    }

    fun loadLoginUuid(): String = prefs.getString(KEY_LOGIN_UUID, null).orEmpty()

    fun ensureLoginUuid(forceNew: Boolean = false): String {
        if (!forceNew) {
            val existing = prefs.getString(KEY_LOGIN_UUID, null)?.trim().orEmpty()
            if (existing.isNotEmpty()) return existing
        }
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_LOGIN_UUID, created).commit()
        return created
    }

    fun loadAccountLabel(): String = prefs.getString(KEY_ACCOUNT_LABEL, null).orEmpty()

    fun saveAccountLabel(label: String) {
        prefs.edit().putString(KEY_ACCOUNT_LABEL, label.trim()).commit()
    }

    fun loadSessionSync(): SdkSession? {
        val raw = prefs.getString(KEY_SESSION_JSON, null)?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return runCatching { json.decodeFromString<SdkSession>(raw) }.getOrNull()
    }

    fun toAppSession(sdkSession: SdkSession): AppSession {
        val stableToken = sdkSession.refreshToken.ifBlank { sdkSession.accessToken }
        return AppSession(
            token = stableToken,
            expiresAt = PikPakConfig.SENTINEL_EXPIRES_AT_MS,
            loginUuid = ensureLoginUuid(forceNew = false),
        )
    }

    override suspend fun load(account: String): SdkSession? = mutex.withLock {
        if (account != PikPakConfig.ACTIVE_ACCOUNT_KEY) return@withLock null
        loadSessionSync()
    }

    override suspend fun save(account: String, session: SdkSession) = mutex.withLock {
        if (account != PikPakConfig.ACTIVE_ACCOUNT_KEY) return@withLock
        val encoded = json.encodeToString(session)
        val ok = prefs.edit()
            .putString(KEY_SESSION_JSON, encoded)
            .apply {
                if (!session.deviceId.isNullOrBlank()) {
                    putString(KEY_DEVICE_ID, session.deviceId)
                }
            }
            .commit()
        check(ok) { "无法保存 PikPak 登录会话" }
    }

    override suspend fun clear(account: String) = mutex.withLock {
        if (account != PikPakConfig.ACTIVE_ACCOUNT_KEY) return@withLock
        prefs.edit()
            .remove(KEY_SESSION_JSON)
            .remove(KEY_ACCOUNT_LABEL)
            .remove(KEY_LOGIN_UUID)
            .commit()
    }

    private companion object {
        const val PREFS_NAME = "cloud123_pikpak_session"
        const val KEY_SESSION_JSON = "session_json"
        const val KEY_DEVICE_ID = "device_id"
        const val KEY_LOGIN_UUID = "login_uuid"
        const val KEY_ACCOUNT_LABEL = "account_label"
    }
}
