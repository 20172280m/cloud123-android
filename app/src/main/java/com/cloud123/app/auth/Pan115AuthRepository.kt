package com.cloud123.app.auth

import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.Pan115Config
import com.cloud123.app.core.Pan115Credential
import com.cloud123.app.core.Pan115QrApp
import com.cloud123.app.core.Session
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.data.remote.Pan115HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import java.util.UUID

data class Pan115QrInit(
    val uid: String,
    val time: Long,
    val sign: String,
    val qrPayload: String,
    val app: Pan115QrApp = Pan115QrApp.WEB,
)

sealed interface Pan115QrPollOutcome {
    data object Waiting : Pan115QrPollOutcome
    data object Scanned : Pan115QrPollOutcome
    data class LoggedIn(val stored: Pan115StoredSession) : Pan115QrPollOutcome
    data class Expired(val message: String) : Pan115QrPollOutcome
    data class Canceled(val message: String) : Pan115QrPollOutcome
    data class Failure(val message: String) : Pan115QrPollOutcome
}

/**
 * 115 网盘认证仓库：
 * 1) 扫码登录（qrcodeapi token → 状态轮询 → passportapi/{app}/login/qrcode 获取 UID/CID/SEID/KID）
 * 2) 手动粘贴 Cookie 导入登录（使用 my.115.com/?ct=guide&ac=status 轻校验，不踢出其他设备）
 */
class Pan115AuthRepository(
    private val store: Pan115SessionPersistence,
    private val http: Pan115HttpClient,
) : AuthGateway {
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    override val state: StateFlow<AuthState> = _state.asStateFlow()

    private val lock = Mutex()
    @Volatile private var current: Pan115StoredSession = Pan115StoredSession()
    @Volatile private var storageWarning: String? = null

    init {
        http.credentialProvider = { current.credential.takeIf { it.isValid } }
        http.onSessionExpired = {
            val token = currentTokenOrNull()
            if (token != null) invalidate(token)
        }
    }

    override fun takeStorageWarning(): String? {
        val warn = storageWarning
        storageWarning = null
        return warn
    }

    override suspend fun restore() {
        val loaded = try {
            store.load()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            storageWarning = "读取 115 登录状态失败，请重新登录"
            Pan115StoredSession()
        }
        lock.withLock {
            current = loaded
            _state.value = if (loaded.hasLogin()) AuthState.LoggedIn(loaded.toSession()) else AuthState.LoggedOut
        }
    }

    fun currentCredentialOrNull(): Pan115Credential? = current.credential.takeIf { it.isValid }

    fun currentQrApp(): Pan115QrApp = current.qrApp

    override fun currentTokenOrNull(): String? =
        current.takeIf { it.hasLogin() }?.credential?.toCookieHeader()

    override fun requireToken(): String =
        currentTokenOrNull() ?: throw AuthExpiredException("请先登录 115 网盘")

    override fun loginUuid(): String = current.loginUuid

    override fun ensureCurrent(expectedToken: String) {
        val actual = currentTokenOrNull() ?: throw AuthExpiredException("请先登录 115 网盘")
        if (actual != expectedToken) throw AuthExpiredException("115 登录会话已变更")
    }

    override suspend fun invalidate(expectedToken: String) {
        val changed = lock.withLock {
            if (currentTokenOrNull() != expectedToken) return@withLock false
            current = Pan115StoredSession(qrApp = current.qrApp)
            _state.value = AuthState.LoggedOut
            true
        }
        if (changed) {
            runCatching { store.clear() }
        }
    }

    override suspend fun watchExpiry(expected: Session) {
        // Cookie 协议无固定本地过期时间戳，失效由服务端 errno=99 / 990001 / 40101035 实时触发。
    }

    override suspend fun logout() {
        lock.withLock {
            current = Pan115StoredSession(qrApp = current.qrApp)
            _state.value = AuthState.LoggedOut
        }
        runCatching { store.clear() }
    }

    suspend fun startQrLogin(app: Pan115QrApp = current.qrApp): Result<Pan115QrInit> = withContext(Dispatchers.IO) {
        runCatching {
            val resp = http.getJson(
                url = Pan115Config.API_QRCODE_TOKEN_FMT.format(app.key),
                authenticated = false,
            )
            val data = resp["data"] as? JsonObject ?: resp
            parseQrInit(data, app)
        }
    }

    internal companion object {
        fun parseQrInit(data: JsonObject, app: Pan115QrApp): Pan115QrInit {
            val uid = JsonDeep.findString(data, listOf("uid")).orEmpty()
            val time = JsonDeep.findLong(data, listOf("time")) ?: 0L
            val sign = JsonDeep.findString(data, listOf("sign")).orEmpty()
            // 部分扫码端（如 tv/apple_tv/ipad/qipad/os_*）不返回 qrcode 字段，且官方 PNG 均使用 yun.115.com/scan/dg-。
            val qrcode = JsonDeep.findString(data, listOf("qrcode"))
                ?.takeIf { it.isNotBlank() }
                ?.replace("https://115.com/scan/", "https://yun.115.com/scan/")
                ?: if (uid.isNotBlank()) Pan115Config.API_QRCODE_URL_FMT.format(uid) else ""
            require(uid.isNotBlank() && time > 0L && sign.isNotBlank() && qrcode.isNotBlank()) {
                "115 未返回有效的二维码信息，请重试"
            }
            return Pan115QrInit(uid = uid, time = time, sign = sign, qrPayload = qrcode, app = app)
        }
    }

    suspend fun pollQrLogin(init: Pan115QrInit): Pan115QrPollOutcome = withContext(Dispatchers.IO) {
        try {
            val resp = http.getJson(
                url = Pan115Config.API_QRCODE_STATUS,
                query = mapOf(
                    "uid" to init.uid,
                    "time" to init.time.toString(),
                    "sign" to init.sign,
                    "_" to (System.currentTimeMillis() / 1000L).toString(),
                ),
                authenticated = false,
                longPoll = true,
            )
            val data = resp["data"] as? JsonObject ?: resp
            val status = JsonDeep.findInt(data, listOf("status")) ?: 0
            val msg = JsonDeep.findString(data, listOf("msg")).orEmpty()
            when (status) {
                0 -> Pan115QrPollOutcome.Waiting
                1 -> Pan115QrPollOutcome.Scanned
                -1 -> Pan115QrPollOutcome.Expired(msg.ifBlank { "二维码已过期，请刷新" })
                -2 -> Pan115QrPollOutcome.Canceled(msg.ifBlank { "已在手机取消登录" })
                2 -> {
                    val loginResp = http.postForm(
                        url = Pan115Config.API_QRCODE_LOGIN_FMT.format(init.app.key),
                        form = listOf(
                            "account" to init.uid,
                            "app" to init.app.key,
                        ),
                        authenticated = false,
                    )
                    val loginData = loginResp["data"] as? JsonObject ?: loginResp
                    val cookieObj = loginData["cookie"] as? JsonObject ?: loginData
                    val credential = Pan115Credential(
                        uid = JsonDeep.findString(cookieObj, listOf("UID", "uid")).orEmpty(),
                        cid = JsonDeep.findString(cookieObj, listOf("CID", "cid")).orEmpty(),
                        seid = JsonDeep.findString(cookieObj, listOf("SEID", "seid")).orEmpty(),
                        kid = JsonDeep.findString(cookieObj, listOf("KID", "kid")).orEmpty(),
                    )
                    if (!credential.isValid) {
                        return@withContext Pan115QrPollOutcome.Failure("扫码确认成功但未返回有效 Cookie，请换扫码端重试")
                    }
                    val nav = runCatching {
                        http.getJson(
                            url = Pan115Config.API_USER_NAV,
                            query = mapOf("_" to (System.currentTimeMillis() / 1000L).toString()),
                            credentialOverride = credential,
                        )
                    }.getOrNull()
                    val saved = commitCredential(credential, nav, init.app)
                    Pan115QrPollOutcome.LoggedIn(saved)
                }
                else -> Pan115QrPollOutcome.Failure(msg.ifBlank { "未知扫码状态：$status" })
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: java.net.SocketTimeoutException) {
            // 115 /get/status/ 是长轮询接口，读超时仅代表当前周期内尚未扫码，继续轮询。
            Pan115QrPollOutcome.Waiting
        } catch (_: java.io.InterruptedIOException) {
            Pan115QrPollOutcome.Waiting
        } catch (error: Exception) {
            Pan115QrPollOutcome.Failure(error.message?.takeIf { it.isNotBlank() } ?: "查询扫码状态失败")
        }
    }

    suspend fun loginWithCookie(rawCookie: String): LoginOutcome = withContext(Dispatchers.IO) {
        val credential = Pan115Credential.fromCookieString(rawCookie)
            ?: return@withContext LoginOutcome.Failure("Cookie 格式无效，需包含 UID、CID、SEID")
        try {
            val statusResp = http.getJson(
                url = Pan115Config.API_STATUS_CHECK,
                query = mapOf("_" to System.currentTimeMillis().toString()),
                credentialOverride = credential,
                checkState = false,
            )
            val alive = JsonDeep.findBoolean(statusResp, listOf("state")) ?: false
            if (!alive) {
                return@withContext LoginOutcome.Failure("115 Cookie 已失效或无法登录，请重新获取")
            }
            val nav = runCatching {
                http.getJson(
                    url = Pan115Config.API_USER_NAV,
                    query = mapOf("_" to (System.currentTimeMillis() / 1000L).toString()),
                    credentialOverride = credential,
                )
            }.getOrNull()
            commitCredential(credential, nav, current.qrApp)
            LoginOutcome.Ok
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            LoginOutcome.Failure(error.message?.takeIf { it.isNotBlank() } ?: "验证 115 Cookie 失败")
        }
    }

    private suspend fun commitCredential(
        credential: Pan115Credential,
        nav: JsonObject?,
        qrApp: Pan115QrApp,
    ): Pan115StoredSession {
        val userId = nav?.let { JsonDeep.findString(it, listOf("user_id", "uid", "id")) }
            ?.takeIf { it.isNotBlank() }
            ?: credential.numericUserId
        val userName = nav?.let { JsonDeep.findString(it, listOf("user_name", "name", "nickname")) }.orEmpty()
        val stored = Pan115StoredSession(
            credential = credential,
            loginUuid = UUID.randomUUID().toString(),
            cachedUserId = userId,
            cachedName = userName,
            qrApp = qrApp,
        )
        store.save(stored)
        lock.withLock {
            current = stored
            _state.value = AuthState.LoggedIn(stored.toSession())
        }
        return stored
    }
}
