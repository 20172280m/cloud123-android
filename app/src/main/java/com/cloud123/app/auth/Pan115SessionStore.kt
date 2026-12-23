package com.cloud123.app.auth

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cloud123.app.core.Pan115Credential
import com.cloud123.app.core.Pan115QrApp
import com.cloud123.app.core.Session
import kotlinx.coroutines.flow.first
import java.util.UUID

private val Context.pan115SessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "pan115_session",
    corruptionHandler = ReplaceFileCorruptionHandler { androidx.datastore.preferences.core.emptyPreferences() },
)

data class Pan115StoredSession(
    val credential: Pan115Credential = Pan115Credential(),
    val loginUuid: String = "",
    val cachedUserId: String = "",
    val cachedName: String = "",
    val qrApp: Pan115QrApp = Pan115QrApp.WEB,
) {
    fun hasLogin(): Boolean = credential.isValid

    fun toSession(): Session = Session(
        token = credential.toCookieHeader(),
        expiresAt = Long.MAX_VALUE / 2,
        loginUuid = loginUuid,
    )
}

interface Pan115SessionPersistence {
    suspend fun load(): Pan115StoredSession
    suspend fun save(stored: Pan115StoredSession)
    suspend fun clear()
}

/** 独立持久化 115 网盘 Cookie 会话（与 123 / 光鸭完全隔离）。 */
class Pan115SessionStore(private val context: Context) : Pan115SessionPersistence {
    private val revokedPrefs
        get() = context.applicationContext.getSharedPreferences("pan115_session_control", Context.MODE_PRIVATE)
    private val revokedKey = "logout_revoked"
    private val uidKey = stringPreferencesKey("p115_uid")
    private val cidKey = stringPreferencesKey("p115_cid")
    private val seidKey = stringPreferencesKey("p115_seid")
    private val kidKey = stringPreferencesKey("p115_kid")
    private val uuidKey = stringPreferencesKey("p115_login_uuid")
    private val userIdKey = stringPreferencesKey("p115_user_id")
    private val nameKey = stringPreferencesKey("p115_user_name")
    private val qrAppKey = stringPreferencesKey("p115_qr_app")

    override suspend fun load(): Pan115StoredSession {
        val prefs = context.pan115SessionDataStore.data.first()
        val qrApp = Pan115QrApp.fromKey(prefs[qrAppKey])
        if (revokedPrefs.getBoolean(revokedKey, false)) {
            runCatching {
                context.pan115SessionDataStore.edit { values ->
                    values.remove(uidKey)
                    values.remove(cidKey)
                    values.remove(seidKey)
                    values.remove(kidKey)
                    values.remove(uuidKey)
                    values.remove(userIdKey)
                    values.remove(nameKey)
                }
            }
            return Pan115StoredSession(qrApp = qrApp)
        }
        return Pan115StoredSession(
            credential = Pan115Credential(
                uid = prefs[uidKey].orEmpty(),
                cid = prefs[cidKey].orEmpty(),
                seid = prefs[seidKey].orEmpty(),
                kid = prefs[kidKey].orEmpty(),
            ),
            loginUuid = prefs[uuidKey].orEmpty(),
            cachedUserId = prefs[userIdKey].orEmpty(),
            cachedName = prefs[nameKey].orEmpty(),
            qrApp = qrApp,
        )
    }

    override suspend fun save(stored: Pan115StoredSession) {
        context.pan115SessionDataStore.edit { prefs ->
            prefs[uidKey] = stored.credential.uid
            prefs[cidKey] = stored.credential.cid
            prefs[seidKey] = stored.credential.seid
            if (stored.credential.kid.isNotBlank()) prefs[kidKey] = stored.credential.kid else prefs.remove(kidKey)
            prefs[uuidKey] = stored.loginUuid.ifBlank { UUID.randomUUID().toString() }
            if (stored.cachedUserId.isNotBlank()) prefs[userIdKey] = stored.cachedUserId else prefs.remove(userIdKey)
            if (stored.cachedName.isNotBlank()) prefs[nameKey] = stored.cachedName else prefs.remove(nameKey)
            prefs[qrAppKey] = stored.qrApp.key
        }
        check(revokedPrefs.edit().remove(revokedKey).commit()) { "无法更新 115 本机登录状态" }
    }

    override suspend fun clear() {
        check(revokedPrefs.edit().putBoolean(revokedKey, true).commit()) { "无法记录 115 退出状态" }
        context.pan115SessionDataStore.edit { prefs ->
            prefs.remove(uidKey)
            prefs.remove(cidKey)
            prefs.remove(seidKey)
            prefs.remove(kidKey)
            prefs.remove(uuidKey)
            prefs.remove(userIdKey)
            prefs.remove(nameKey)
        }
    }
}
