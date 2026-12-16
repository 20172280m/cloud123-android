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

class SessionStore(private val context: Context) : SessionPersistence {
    private val tokenKey = stringPreferencesKey("accessToken")
    private val expiresKey = longPreferencesKey("expiresAt")
    private val uuidKey = stringPreferencesKey("loginUuid")

    override suspend fun load(): Session {
        val prefs = context.sessionDataStore.data.first()
        return Session(
            token = prefs[tokenKey] ?: "",
            expiresAt = prefs[expiresKey] ?: 0L,
            loginUuid = prefs[uuidKey].orEmpty(),
        )
    }

    override suspend fun save(session: Session) {
        context.sessionDataStore.edit { prefs ->
            prefs[tokenKey] = session.token
            prefs[expiresKey] = session.expiresAt
            prefs[uuidKey] = session.loginUuid
        }
    }

    override suspend fun clear() {
        context.sessionDataStore.edit { prefs ->
            prefs.remove(tokenKey)
            prefs.remove(expiresKey)
            prefs.remove(uuidKey)
        }
    }
}
