package com.cloud123.app.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

private val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cloud123_session",
    // 只重建损坏的会话文件，账号分区和未完成的传输不受影响。
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

data class Session(val token: String, val expiresAt: Long, val loginUuid: String = "") {
    fun isValid(now: Long = System.currentTimeMillis()): Boolean = token.isNotEmpty() && expiresAt > now
}

/** 登录态持久化，字段与鸿蒙端 TokenStore 对齐。 */
interface SessionPersistence {
    suspend fun load(): Session
    suspend fun save(session: Session)
    suspend fun clear()
}

internal fun sessionAfterLogoutMarker(stored: Session, revoked: Boolean): Session =
    if (revoked) Session("", 0) else stored

class SessionStore(private val context: Context) : SessionPersistence {
    private val revokedPrefs get() = context.applicationContext.getSharedPreferences("cloud123_session_control", Context.MODE_PRIVATE)
    private val revokedKey = "logout_revoked"
    private val tokenKey = stringPreferencesKey("accessToken")
    private val expiresKey = longPreferencesKey("expiresAt")
    private val uuidKey = stringPreferencesKey("loginUuid")

    override suspend fun load(): Session {
        val prefs = context.sessionDataStore.data.first()
        val stored = Session(
            token = prefs[tokenKey] ?: "",
            expiresAt = prefs[expiresKey] ?: 0L,
            loginUuid = prefs[uuidKey].orEmpty(),
        )
        val revoked = revokedPrefs.getBoolean(revokedKey, false)
        if (revoked) {
            try {
                context.sessionDataStore.edit { values ->
                    values.remove(tokenKey); values.remove(expiresKey); values.remove(uuidKey)
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // The durable marker still blocks this token if cleanup cannot complete.
            }
        }
        return sessionAfterLogoutMarker(stored, revoked)
    }

    override suspend fun save(session: Session) {
        context.sessionDataStore.edit { prefs ->
            prefs[tokenKey] = session.token
            prefs[expiresKey] = session.expiresAt
            prefs[uuidKey] = session.loginUuid
        }
        check(revokedPrefs.edit().remove(revokedKey).commit()) { "无法更新本机登录状态" }
    }

    override suspend fun clear() {
        var markerError: Exception? = null
        try {
            if (!revokedPrefs.edit().putBoolean(revokedKey, true).commit()) {
                markerError = java.io.IOException("无法保存本机退出状态")
            }
        } catch (error: Exception) { markerError = error }

        var clearError: Exception? = null
        try {
            context.sessionDataStore.edit { prefs ->
                prefs.remove(tokenKey)
                prefs.remove(expiresKey)
                prefs.remove(uuidKey)
            }
        } catch (error: Exception) { clearError = error }
        val failure = clearError ?: markerError
        if (failure != null) throw failure
    }
}
