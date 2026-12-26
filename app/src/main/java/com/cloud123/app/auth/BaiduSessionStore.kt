package com.cloud123.app.auth

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cloud123.app.core.BaiduCredential
import com.cloud123.app.core.Session
import kotlinx.coroutines.flow.first
import java.util.UUID

private val Context.baiduSessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "baidu_session",
    corruptionHandler = ReplaceFileCorruptionHandler { androidx.datastore.preferences.core.emptyPreferences() },
)

data class BaiduStoredSession(
    val credential: BaiduCredential = BaiduCredential(),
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

interface BaiduSessionPersistence {
    suspend fun load(): BaiduStoredSession
    suspend fun save(stored: BaiduStoredSession)
    suspend fun clear()
}

/** 独立持久化百度网盘 Cookie 会话（与 123 / 光鸭 / 115 完全隔离）。 */
class BaiduSessionStore(private val context: Context) : BaiduSessionPersistence {
    private val revokedPrefs
        get() = context.applicationContext.getSharedPreferences("baidu_session_control", Context.MODE_PRIVATE)
    private val revokedKey = "logout_revoked"
    private val bdussKey = stringPreferencesKey("baidu_bduss")
    private val stokenKey = stringPreferencesKey("baidu_stoken")
    private val baiduidKey = stringPreferencesKey("baidu_baiduid")
    private val ptokenKey = stringPreferencesKey("baidu_ptoken")
    private val uuidKey = stringPreferencesKey("baidu_login_uuid")
    private val userIdKey = stringPreferencesKey("baidu_user_id")
    private val nameKey = stringPreferencesKey("baidu_user_name")

    override suspend fun load(): BaiduStoredSession {
        val prefs = context.baiduSessionDataStore.data.first()
        if (revokedPrefs.getBoolean(revokedKey, false)) {
            runCatching {
                context.baiduSessionDataStore.edit { values ->
                    values.remove(bdussKey)
                    values.remove(stokenKey)
                    values.remove(baiduidKey)
                    values.remove(ptokenKey)
                    values.remove(uuidKey)
                    values.remove(userIdKey)
                    values.remove(nameKey)
                }
            }
            return BaiduStoredSession()
        }
        return BaiduStoredSession(
            credential = BaiduCredential(
                bduss = prefs[bdussKey].orEmpty(),
                stoken = prefs[stokenKey].orEmpty(),
                baiduid = prefs[baiduidKey].orEmpty(),
                ptoken = prefs[ptokenKey].orEmpty(),
            ),
            loginUuid = prefs[uuidKey].orEmpty(),
            cachedUserId = prefs[userIdKey].orEmpty(),
            cachedName = prefs[nameKey].orEmpty(),
        )
    }

    override suspend fun save(stored: BaiduStoredSession) {
        context.baiduSessionDataStore.edit { prefs ->
            prefs[bdussKey] = stored.credential.bduss
            if (stored.credential.stoken.isNotBlank()) prefs[stokenKey] = stored.credential.stoken else prefs.remove(stokenKey)
            if (stored.credential.baiduid.isNotBlank()) prefs[baiduidKey] = stored.credential.baiduid else prefs.remove(baiduidKey)
            if (stored.credential.ptoken.isNotBlank()) prefs[ptokenKey] = stored.credential.ptoken else prefs.remove(ptokenKey)
            prefs[uuidKey] = stored.loginUuid.ifBlank { UUID.randomUUID().toString() }
            if (stored.cachedUserId.isNotBlank()) prefs[userIdKey] = stored.cachedUserId else prefs.remove(userIdKey)
            if (stored.cachedName.isNotBlank()) prefs[nameKey] = stored.cachedName else prefs.remove(nameKey)
        }
        check(revokedPrefs.edit().remove(revokedKey).commit()) { "无法更新百度网盘本机登录状态" }
    }

    override suspend fun clear() {
        check(revokedPrefs.edit().putBoolean(revokedKey, true).commit()) { "无法记录百度网盘退出状态" }
        context.baiduSessionDataStore.edit { prefs ->
            prefs.remove(bdussKey)
            prefs.remove(stokenKey)
            prefs.remove(baiduidKey)
            prefs.remove(ptokenKey)
            prefs.remove(uuidKey)
            prefs.remove(userIdKey)
            prefs.remove(nameKey)
        }
    }
}
