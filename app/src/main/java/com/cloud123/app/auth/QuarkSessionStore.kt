package com.cloud123.app.auth

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cloud123.app.core.QuarkCredential
import com.cloud123.app.core.Session
import kotlinx.coroutines.flow.first
import java.util.UUID

private val Context.quarkSessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "quark_session",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

data class QuarkStoredSession(
    val credential: QuarkCredential = QuarkCredential(),
    val loginUuid: String = "",
    val cachedUserId: String = "",
    val cachedName: String = "",
) {
    fun hasLogin(): Boolean = credential.isValid

    fun toSession(): Session = Session(
        token = credential.toCookieHeader(),
        expiresAt = Long.MAX_VALUE / 2,
        loginUuid = loginUuid,
    )
}

interface QuarkSessionPersistence {
    suspend fun load(): QuarkStoredSession
    suspend fun save(stored: QuarkStoredSession)
    suspend fun clear()
}

/** 独立持久化夸克网盘 Cookie 会话（与 123 / 光鸭 / 115 / 百度 / PikPak 完全隔离）。 */
class QuarkSessionStore(private val context: Context) : QuarkSessionPersistence {
    private val revokedPrefs
        get() = context.applicationContext.getSharedPreferences("quark_session_control", Context.MODE_PRIVATE)
    private val revokedKey = "logout_revoked"
    private val pusKey = stringPreferencesKey("quark_pus")
    private val puusKey = stringPreferencesKey("quark_puus")
    private val rawCookieKey = stringPreferencesKey("quark_raw_cookie")
    private val uuidKey = stringPreferencesKey("quark_login_uuid")
    private val userIdKey = stringPreferencesKey("quark_user_id")
    private val nameKey = stringPreferencesKey("quark_user_name")

    override suspend fun load(): QuarkStoredSession {
        val prefs = context.quarkSessionDataStore.data.first()
        if (revokedPrefs.getBoolean(revokedKey, false)) {
            runCatching {
                context.quarkSessionDataStore.edit { values ->
                    values.remove(pusKey)
                    values.remove(puusKey)
                    values.remove(rawCookieKey)
                    values.remove(uuidKey)
                    values.remove(userIdKey)
                    values.remove(nameKey)
                }
            }
            return QuarkStoredSession()
        }
        return QuarkStoredSession(
            credential = QuarkCredential(
                pus = prefs[pusKey].orEmpty(),
                puus = prefs[puusKey].orEmpty(),
                rawCookie = prefs[rawCookieKey].orEmpty(),
            ),
            loginUuid = prefs[uuidKey].orEmpty(),
            cachedUserId = prefs[userIdKey].orEmpty(),
            cachedName = prefs[nameKey].orEmpty(),
        )
    }

    override suspend fun save(stored: QuarkStoredSession) {
        context.quarkSessionDataStore.edit { prefs ->
            if (stored.credential.pus.isNotBlank()) prefs[pusKey] = stored.credential.pus else prefs.remove(pusKey)
            if (stored.credential.puus.isNotBlank()) prefs[puusKey] = stored.credential.puus else prefs.remove(puusKey)
            val cookie = stored.credential.toCookieHeader()
            if (cookie.isNotBlank()) prefs[rawCookieKey] = cookie else prefs.remove(rawCookieKey)
            prefs[uuidKey] = stored.loginUuid.ifBlank { UUID.randomUUID().toString() }
            if (stored.cachedUserId.isNotBlank()) prefs[userIdKey] = stored.cachedUserId else prefs.remove(userIdKey)
            if (stored.cachedName.isNotBlank()) prefs[nameKey] = stored.cachedName else prefs.remove(nameKey)
        }
        check(revokedPrefs.edit().remove(revokedKey).commit()) { "无法更新夸克网盘本机登录状态" }
    }

    override suspend fun clear() {
        check(revokedPrefs.edit().putBoolean(revokedKey, true).commit()) { "无法记录夸克网盘退出状态" }
        context.quarkSessionDataStore.edit { prefs ->
            prefs.remove(pusKey)
            prefs.remove(puusKey)
            prefs.remove(rawCookieKey)
            prefs.remove(uuidKey)
            prefs.remove(userIdKey)
            prefs.remove(nameKey)
        }
    }
}
