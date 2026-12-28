package com.cloud123.app.auth

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.QuarkConfig
import com.cloud123.app.core.QuarkCredential
import com.cloud123.app.core.Session
import com.cloud123.app.data.remote.JsonDeep
import com.cloud123.app.data.remote.QuarkHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.util.UUID

data class QuarkQrInit(
    val token: String,
    val requestId: String,
    val scanUrl: String,
)

sealed interface QuarkQrPollOutcome {
    data object Waiting : QuarkQrPollOutcome
    data object Scanned : QuarkQrPollOutcome
    data class LoggedIn(val stored: QuarkStoredSession) : QuarkQrPollOutcome
    data class Expired(val message: String) : QuarkQrPollOutcome
    data class Failure(val message: String) : QuarkQrPollOutcome
}

/**
 * 夸克网盘认证仓库：
 * 1) 夸克 App 扫码登录（getTokenForQrcodeLogin → getServiceTicketByQrcodeToken → pan.quark.cn/account/info 换取 Cookie）
 * 2) 内置网页登录 / 手动粘贴 Cookie 导入登录（核验 `__pus` / `__puus` 并缓存昵称与 UID）
 */
class QuarkAuthRepository(
    private val store: QuarkSessionPersistence,
    private val http: QuarkHttpClient,
) : AuthGateway {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    override val state: StateFlow<AuthState> = _state.asStateFlow()

    private val lock = Mutex()
    @Volatile private var current: QuarkStoredSession = QuarkStoredSession()
    /** 登录/恢复瞬间绑定的稳定会话令牌，避免 Set-Cookie 滚动续期（__puus / ctoken）导致 AccountDataGate 误判会话变更而白屏。 */
    @Volatile private var activeSessionToken: String = ""
    @Volatile private var storageWarning: String? = null

    init {
        http.credentialProvider = { current.credential.takeIf { it.isValid } }
        http.onCookiesRefreshed = { expectedCookie, refreshed ->
            lock.withLock {
                if (!current.hasLogin() || current.credential.toCookieHeader() != expectedCookie) return@withLock
                val next = current.copy(credential = refreshed)
                current = next
                try {
                    store.save(next)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    // 持久化偶发失败不回滚已刷新内存凭据。
                }
            }
        }
        http.onSessionExpired = { failedCookie ->
            val liveCookie = current.takeIf { it.hasLogin() }?.credential?.toCookieHeader()
            if (liveCookie != null && failedCookie.isNotBlank() && liveCookie == failedCookie) {
                invalidate(liveCookie)
            }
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
        } catch (_: Exception) {
            storageWarning = "读取夸克网盘登录状态失败，请重新登录"
            QuarkStoredSession()
        }
        lock.withLock {
            current = loaded
            activeSessionToken = if (loaded.hasLogin()) loaded.credential.toCookieHeader() else ""
            _state.value = if (loaded.hasLogin()) AuthState.LoggedIn(loaded.toSession()) else AuthState.LoggedOut
        }
    }

    fun currentCredentialOrNull(): QuarkCredential? = current.credential.takeIf { it.isValid }

    fun cachedUserId(): String = current.cachedUserId

    fun cachedName(): String = current.cachedName

    override fun currentTokenOrNull(): String? =
        current.takeIf { it.hasLogin() }?.let { activeSessionToken.ifBlank { it.credential.toCookieHeader() } }

    override fun requireToken(): String =
        current.takeIf { it.hasLogin() }?.credential?.toCookieHeader()
            ?: throw AuthExpiredException("请先登录夸克网盘")

    override fun loginUuid(): String = current.loginUuid

    override fun ensureCurrent(expectedToken: String) {
        val liveCookie = current.takeIf { it.hasLogin() }?.credential?.toCookieHeader()
            ?: throw AuthExpiredException("请先登录夸克网盘")
        if (expectedToken != activeSessionToken && expectedToken != liveCookie) {
            throw AuthExpiredException("夸克网盘登录会话已变更")
        }
    }

    override suspend fun invalidate(expectedToken: String) {
        lock.withLock {
            if (!current.hasLogin()) return@withLock
            val liveCookie = current.credential.toCookieHeader()
            if (expectedToken != activeSessionToken && expectedToken != liveCookie) return@withLock
            current = QuarkStoredSession()
            activeSessionToken = ""
            store.clear()
            _state.value = AuthState.LoggedOut
        }
    }

    override suspend fun watchExpiry(expected: Session) {
        // Cookie 会话由服务端 401 / 31001 实时触发失效。
    }

    override suspend fun logout() {
        lock.withLock {
            current = QuarkStoredSession()
            activeSessionToken = ""
            store.clear()
            _state.value = AuthState.LoggedOut
        }
    }

    suspend fun startQrLogin(): QuarkQrInit {
        val requestId = UUID.randomUUID().toString()
        val resp = http.getJson(
            url = QuarkConfig.API_QR_TOKEN,
            query = mapOf(
                "client_id" to QuarkConfig.CLIENT_ID,
                "v" to "1.2",
                "request_id" to requestId,
            ),
            includeClientParams = false,
            authenticated = false,
            checkCode = false,
        )
        val status = (resp["status"] as? JsonPrimitive)?.intOrNull ?: 0
        val data = resp["data"] as? JsonObject
        val members = data?.get("members") as? JsonObject
        val token = JsonDeep.findString(members ?: data ?: resp, listOf("token")).orEmpty()
        if (status != 2000000 && token.isBlank()) {
            val msg = (resp["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            throw ApiException(msg.ifBlank { "获取夸克扫码登录二维码失败" })
        }
        if (token.isBlank()) throw ApiException("夸克未返回二维码 token")
        return QuarkQrInit(
            token = token,
            requestId = requestId,
            scanUrl = QuarkConfig.qrScanUrl(token),
        )
    }

    suspend fun pollQrLogin(init: QuarkQrInit): QuarkQrPollOutcome {
        return try {
            val resp = http.getJson(
                url = QuarkConfig.API_QR_QUERY,
                query = mapOf(
                    "client_id" to QuarkConfig.CLIENT_ID,
                    "v" to "1.2",
                    "request_id" to init.requestId,
                    "token" to init.token,
                ),
                includeClientParams = false,
                authenticated = false,
                checkCode = false,
            )
            val status = (resp["status"] as? JsonPrimitive)?.intOrNull ?: 0
            val data = resp["data"] as? JsonObject
            val members = data?.get("members") as? JsonObject
            when (status) {
                2000000 -> {
                    val ticket = JsonDeep.findString(members ?: data ?: resp, listOf("service_ticket")).orEmpty()
                    if (ticket.isBlank()) return QuarkQrPollOutcome.Failure("扫码成功但未返回 service_ticket")
                    val exchanged = exchangeServiceTicket(ticket)
                    QuarkQrPollOutcome.LoggedIn(exchanged)
                }
                50004001 -> QuarkQrPollOutcome.Waiting
                50004002 -> QuarkQrPollOutcome.Expired("二维码已过期，请刷新重试")
                50004003 -> QuarkQrPollOutcome.Scanned
                else -> {
                    val msg = (resp["message"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    if (msg.contains("过期") || msg.contains("expire", true)) {
                        QuarkQrPollOutcome.Expired(msg.ifBlank { "二维码已过期" })
                    } else {
                        QuarkQrPollOutcome.Waiting
                    }
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            QuarkQrPollOutcome.Failure(e.message ?: "查询扫码状态失败")
        }
    }

    private suspend fun exchangeServiceTicket(serviceTicket: String): QuarkStoredSession {
        val raw = http.getRaw(
            url = QuarkConfig.API_ACCOUNT_INFO,
            query = mapOf(
                "st" to serviceTicket,
                "lw" to "scan",
                "fr" to "pc",
                "platform" to "pc",
            ),
            authenticated = false,
        )
        val mergedCred = QuarkCredential().mergeSetCookies(raw.setCookies)
        if (!mergedCred.isValid) {
            throw ApiException("未能从夸克扫码回执中提取登录 Cookie（__pus / __puus）")
        }
        val infoObj = runCatching { json.parseToJsonElement(raw.body) as? JsonObject }.getOrNull()
        val data = infoObj?.get("data") as? JsonObject
        val targetObj = data ?: infoObj ?: JsonObject(emptyMap())
        val uid = JsonDeep.findString(targetObj, listOf("uid", "user_id", "userId", "suid"))
            ?.takeIf { it.isNotBlank() }
            ?: (targetObj["id"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
            ?: mergedCred.stableFallbackUid()
        val nickname = JsonDeep.findString(data ?: infoObj ?: JsonObject(emptyMap()), listOf("nickname", "name")).orEmpty()
        val stored = QuarkStoredSession(
            credential = mergedCred,
            loginUuid = UUID.randomUUID().toString(),
            cachedUserId = uid,
            cachedName = nickname.ifBlank { "夸克用户" },
        )
        saveAndActivate(stored)
        return stored
    }

    /** 校验并激活手动导入或内置网页登录获得的 Cookie。 */
    suspend fun loginWithCookie(
        rawCookie: String,
        beforeCommit: suspend () -> Unit = {},
    ): QuarkStoredSession {
        val parsed = QuarkCredential.fromCookieString(rawCookie)
            ?: throw ApiException("未识别到有效夸克 Cookie（需包含 __pus 或 __puus）")
        val resp = http.getJson(
            url = QuarkConfig.API_ACCOUNT_INFO,
            query = mapOf("fr" to "pc", "platform" to "pc"),
            includeClientParams = false,
            authenticated = false,
            credentialOverride = parsed,
            checkCode = false,
        )
        val success = (resp["success"] as? JsonPrimitive)?.contentOrNull?.equals("true", true) == true
        val data = resp["data"] as? JsonObject
        val nickname = JsonDeep.findString(data ?: resp, listOf("nickname", "name")).orEmpty()
        val targetObj = data ?: resp
        val uid = JsonDeep.findString(targetObj, listOf("uid", "user_id", "userId", "suid")).orEmpty()
            .ifBlank { (targetObj["id"] as? JsonPrimitive)?.contentOrNull?.trim().takeUnless { it.isNullOrEmpty() || it.equals("null", true) }.orEmpty() }
        if (!success && nickname.isBlank() && uid.isBlank()) {
            // 兜底用 member 接口二次校验（部分账号仅带 __puus）
            val member = try {
                http.getJson(
                    url = QuarkConfig.API_MEMBER,
                    query = mapOf("fetch_subscribe" to "true", "_ch" to "home"),
                    authenticated = false,
                    credentialOverride = parsed,
                    checkCode = true,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (expired: AuthExpiredException) {
                throw expired
            } catch (err: Exception) {
                throw ApiException(err.message?.takeIf { it.isNotBlank() } ?: "夸克 Cookie 校验失败，请重新登录或复制完整 Cookie")
            }
            val mData = member["data"] as? JsonObject ?: member
            val mUid = JsonDeep.findString(mData, listOf("uid", "user_id", "userId", "suid"))
                ?.takeIf { it.isNotBlank() }
                ?: (mData["id"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }
                ?: parsed.stableFallbackUid()
            val stored = QuarkStoredSession(
                credential = parsed,
                loginUuid = UUID.randomUUID().toString(),
                cachedUserId = mUid,
                cachedName = nickname.ifBlank { "夸克用户" },
            )
            beforeCommit()
            saveAndActivate(stored)
            return stored
        }
        val stored = QuarkStoredSession(
            credential = parsed,
            loginUuid = UUID.randomUUID().toString(),
            cachedUserId = uid.ifBlank { parsed.stableFallbackUid() },
            cachedName = nickname.ifBlank { "夸克用户" },
        )
        beforeCommit()
        saveAndActivate(stored)
        return stored
    }

    private suspend fun saveAndActivate(stored: QuarkStoredSession) {
        lock.withLock {
            store.save(stored)
            current = stored
            activeSessionToken = stored.credential.toCookieHeader()
            _state.value = AuthState.LoggedIn(stored.toSession())
        }
    }

    /** 仅用于切换已保存的多账号快照，保留独立凭据。 */
    suspend fun switchStored(rawToken: String): QuarkStoredSession = loginWithCookie(rawToken)
}
