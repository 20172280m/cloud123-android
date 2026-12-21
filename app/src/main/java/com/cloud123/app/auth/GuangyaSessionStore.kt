package com.cloud123.app.auth

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cloud123.app.core.Session
import com.cloud123.app.core.sessionAfterLogoutMarker
import kotlinx.coroutines.flow.first
import java.util.UUID

private val Context.guangyaSessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "guangya_session",
    corruptionHandler = ReplaceFileCorruptionHandler { androidx.datastore.preferences.core.emptyPreferences() },
)

data class GuangyaCredentials(
    val accessToken: String = "",
    val refreshToken: String = "",
    val accessExpiresAt: Long = 0L,
    val loginUuid: String = "",
    val deviceId: String = "",
    val cachedUserId: String = "",
    val cachedPhone: String = "",
) {
    fun hasLogin(): Boolean =
        accessToken.isNotBlank() && (refreshToken.isNotBlank() || accessExpiresAt > System.currentTimeMillis())

    fun toSession(): Session {
        val effectiveExpiry = when {
            refreshToken.isNotBlank() -> Long.MAX_VALUE / 2
            accessExpiresAt > 0L -> accessExpiresAt
            else -> System.currentTimeMillis() + 30L * 24 * 3600 * 1000
        }
        return Session(
            token = accessToken,
            expiresAt = effectiveExpiry,
            loginUuid = loginUuid,
        )
    }
}

interface GuangyaSessionPersistence {
    suspend fun load(): GuangyaCredentials
    suspend fun save(credentials: GuangyaCredentials)
    suspend fun ensureDeviceId(): String
    suspend fun clear()
}

/** 独立持久化光鸭云盘 OAuth 会话与设备标识（与 123 云盘完全隔离）。 */
class GuangyaSessionStore(private val context: Context) : GuangyaSessionPersistence {
    private val revokedPrefs
        get() = context.applicationContext.getSharedPreferences("guangya_session_control", Context.MODE_PRIVATE)
    private val revokedKey = "logout_revoked"
    private val tokenKey = stringPreferencesKey("gy_access_token")
    private val refreshKey = stringPreferencesKey("gy_refresh_token")
    private val expiresKey = longPreferencesKey("gy_expires_at")
    private val uuidKey = stringPreferencesKey("gy_login_uuid")
    private val deviceIdKey = stringPreferencesKey("gy_device_id")
    private val userIdKey = stringPreferencesKey("gy_user_id")
    private val phoneKey = stringPreferencesKey("gy_phone")

    override suspend fun load(): GuangyaCredentials {
        val prefs = context.guangyaSessionDataStore.data.first()
        var deviceId = prefs[deviceIdKey].orEmpty()
        if (deviceId.isBlank()) {
            deviceId = "android-${UUID.randomUUID().toString().replace("-", "").take(16)}"
            runCatching {
                context.guangyaSessionDataStore.edit { it[deviceIdKey] = deviceId }
            }
        }
        val revoked = revokedPrefs.getBoolean(revokedKey, false)
        if (revoked) {
            runCatching {
                context.guangyaSessionDataStore.edit { values ->
                    values.remove(tokenKey)
                    values.remove(refreshKey)
                    values.remove(expiresKey)
                    values.remove(uuidKey)
                    values.remove(userIdKey)
                    values.remove(phoneKey)
                }
            }
            return GuangyaCredentials(deviceId = deviceId)
        }
        val storedSession = sessionAfterLogoutMarker(
            Session(
                token = prefs[tokenKey].orEmpty(),
                expiresAt = prefs[expiresKey] ?: 0L,
                loginUuid = prefs[uuidKey].orEmpty(),
            ),
            revoked = false,
        )
        return GuangyaCredentials(
            accessToken = storedSession.token,
            refreshToken = prefs[refreshKey].orEmpty(),
            accessExpiresAt = storedSession.expiresAt,
            loginUuid = storedSession.loginUuid,
            deviceId = deviceId,
            cachedUserId = prefs[userIdKey].orEmpty(),
            cachedPhone = prefs[phoneKey].orEmpty(),
        )
    }

    override suspend fun save(credentials: GuangyaCredentials) {
        context.guangyaSessionDataStore.edit { prefs ->
            prefs[tokenKey] = credentials.accessToken
            prefs[refreshKey] = credentials.refreshToken
            prefs[expiresKey] = credentials.accessExpiresAt
            prefs[uuidKey] = credentials.loginUuid.ifBlank { UUID.randomUUID().toString() }
            if (credentials.deviceId.isNotBlank()) prefs[deviceIdKey] = credentials.deviceId
            if (credentials.cachedUserId.isNotBlank()) prefs[userIdKey] = credentials.cachedUserId else prefs.remove(userIdKey)
            if (credentials.cachedPhone.isNotBlank()) prefs[phoneKey] = credentials.cachedPhone else prefs.remove(phoneKey)
        }
        check(revokedPrefs.edit().remove(revokedKey).commit()) { "无法更新光鸭本机登录状态" }
    }

    override suspend fun ensureDeviceId(): String {
        val prefs = context.guangyaSessionDataStore.data.first()
        val existing = prefs[deviceIdKey].orEmpty()
        if (existing.isNotBlank()) return existing
        val generated = "android-${UUID.randomUUID().toString().replace("-", "").take(16)}"
        context.guangyaSessionDataStore.edit { it[deviceIdKey] = generated }
        return generated
    }

    override suspend fun clear() {
        var markerError: Exception? = null
        try {
            if (!revokedPrefs.edit().putBoolean(revokedKey, true).commit()) {
                markerError = java.io.IOException("无法保存光鸭退出状态")
            }
        } catch (error: Exception) {
            markerError = error
        }
        var clearError: Exception? = null
        try {
            context.guangyaSessionDataStore.edit { prefs ->
                prefs.remove(tokenKey)
                prefs.remove(refreshKey)
                prefs.remove(expiresKey)
                prefs.remove(uuidKey)
                prefs.remove(userIdKey)
                prefs.remove(phoneKey)
            }
        } catch (error: Exception) {
            clearError = error
        }
        val failure = clearError ?: markerError
        if (failure != null) throw failure
    }
}
