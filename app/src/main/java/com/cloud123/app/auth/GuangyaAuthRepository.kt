package com.cloud123.app.auth

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.GuangyaConfig
import com.cloud123.app.core.Session
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.data.remote.JsonDeep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

sealed interface GuangyaSmsSendOutcome {
    data class Sent(val verificationId: String, val captchaToken: String) : GuangyaSmsSendOutcome
    data class NeedCaptcha(val verifyUrl: String) : GuangyaSmsSendOutcome
    data class Failure(val message: String) : GuangyaSmsSendOutcome
}

data class GuangyaQrInit(
    val deviceCode: String,
    val qrPayload: String,
    val expiresInSec: Int = 300,
    val intervalSec: Int = 5,
)

sealed interface GuangyaQrPollOutcome {
    data object Pending : GuangyaQrPollOutcome
    data object SlowDown : GuangyaQrPollOutcome
    data class LoggedIn(val credentials: GuangyaCredentials) : GuangyaQrPollOutcome
    data class Expired(val message: String) : GuangyaQrPollOutcome
    data class Failure(val message: String) : GuangyaQrPollOutcome
}

/**
 * 光鸭云盘认证仓库：对齐 guangya_flutter AuthNotifier + AuthInterceptor。
 * 支持：
 * 1) 手机验证码登录（5 步 shield/captcha + verification + verify + signin，支持验证滑块 URL 提示）
 * 2) 扫码登录（device/code + 5 秒轮询 /v1/auth/token）
 * 3) 自动 401 refresh_token 无感续期（保持 loginUuid 稳定，避免浏览过程中重置界面）
 */
class GuangyaAuthRepository(
    private val store: GuangyaSessionStore,
    private val http: GuangyaHttpClient,
) : AuthGateway {
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    override val state: StateFlow<AuthState> = _state.asStateFlow()

    private val sessionLock = Mutex()
    private val storageWarning = java.util.concurrent.atomic.AtomicReference<String?>(null)

    @Volatile
    private var credentials: GuangyaCredentials = GuangyaCredentials()

    @Volatile
    private var exposedToken: String = ""

    init {
        http.tokenProvider = { credentials.accessToken }
        http.refreshTokenHandler = { refreshAccessToken() }
        http.onSessionExpired = { logout() }
    }

    override fun takeStorageWarning(): String? = storageWarning.getAndSet(null)

    suspend fun deviceId(): String {
        val current = credentials.deviceId
        if (current.isNotBlank()) return current
        return store.ensureDeviceId().also { generated ->
            credentials = credentials.copy(deviceId = generated)
        }
    }

    override suspend fun restore() = sessionLock.withLock {
        if (_state.value != AuthState.Loading) return@withLock
        val loaded = try {
            withContext(Dispatchers.IO) { store.load() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            storageWarning.set("无法读取光鸭登录信息，请重新登录")
            GuangyaCredentials()
        }
        if (loaded.hasLogin()) {
            val normalized = if (loaded.loginUuid.isBlank()) {
                loaded.copy(loginUuid = UUID.randomUUID().toString())
            } else loaded
            credentials = normalized
            exposedToken = normalized.accessToken
            _state.value = AuthState.LoggedIn(normalized.toSession())
        } else {
            credentials = loaded.copy(accessToken = "", refreshToken = "", accessExpiresAt = 0L, loginUuid = "")
            exposedToken = ""
            if (loaded.accessToken.isNotBlank()) {
                runCatching { withContext(Dispatchers.IO) { store.clear() } }
            }
            _state.value = AuthState.LoggedOut
        }
    }

    suspend fun sendSmsCode(phone: String, captchaTokenOverride: String? = null): GuangyaSmsSendOutcome =
        withContext(Dispatchers.IO) {
            val trimmed = phone.trim()
            if (trimmed.isEmpty()) return@withContext GuangyaSmsSendOutcome.Failure("请输入手机号")
            try {
                val devId = deviceId()
                val initBody = buildJsonObject {
                    put("client_id", GuangyaConfig.CLIENT_ID)
                    put("action", "POST:/v1/auth/verification")
                    put("device_id", devId)
                    put("meta", buildJsonObject { put("phone_number", trimmed) })
                    if (!captchaTokenOverride.isNullOrBlank()) {
                        put("captcha_token", captchaTokenOverride.trim())
                    }
                }
                val initResp = http.accountRequest("/v1/shield/captcha/init", body = initBody)
                val captcha = JsonDeep.findString(initResp, listOf("captcha_token", "captchaToken"))
                if (captcha.isNullOrBlank()) {
                    val verifyUrl = JsonDeep.findString(
                        initResp,
                        listOf("verify_url", "verifyUrl", "url", "captcha_url", "captchaUrl"),
                    )
                    if (!verifyUrl.isNullOrBlank()) {
                        return@withContext GuangyaSmsSendOutcome.NeedCaptcha(verifyUrl)
                    }
                    return@withContext GuangyaSmsSendOutcome.Failure("安全验证初始化失败，请重试")
                }
                val sendResp = http.accountRequest(
                    "/v1/auth/verification",
                    body = buildJsonObject {
                        put("phone_number", trimmed)
                        put("target", "ANY")
                        put("client_id", GuangyaConfig.CLIENT_ID)
                    },
                    extraHeaders = mapOf("x-captcha-token" to captcha),
                )
                val verificationId = JsonDeep.findString(
                    sendResp,
                    listOf("verification_id", "verificationId", "id"),
                ) ?: return@withContext GuangyaSmsSendOutcome.Failure("发送验证码失败，未返回验证标识")
                GuangyaSmsSendOutcome.Sent(verificationId = verificationId, captchaToken = captcha)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                GuangyaSmsSendOutcome.Failure(error.message?.takeIf { it.isNotBlank() } ?: "发送验证码失败")
            }
        }

    suspend fun signInWithSms(
        phone: String,
        verificationId: String,
        code: String,
        captchaToken: String,
    ): LoginOutcome = withContext(Dispatchers.IO) {
        val trimmedPhone = phone.trim()
        val trimmedCode = code.trim()
        if (trimmedPhone.isEmpty() || verificationId.isBlank() || trimmedCode.isEmpty()) {
            return@withContext LoginOutcome.Failure("请先获取验证码并填写完整")
        }
        try {
            val verifyResp = http.accountRequest(
                "/v1/auth/verification/verify",
                body = buildJsonObject {
                    put("verification_id", verificationId)
                    put("verification_code", trimmedCode)
                    put("client_id", GuangyaConfig.CLIENT_ID)
                },
            )
            val verificationToken = JsonDeep.findString(
                verifyResp,
                listOf("verification_token", "verificationToken", "token"),
            ) ?: return@withContext LoginOutcome.Failure("验证码校验失败，请重试")

            val signInResp = http.accountRequest(
                "/v1/auth/signin",
                body = buildJsonObject {
                    put("verification_code", trimmedCode)
                    put("verification_token", verificationToken)
                    put("username", trimmedPhone)
                    put("client_id", GuangyaConfig.CLIENT_ID)
                },
                extraHeaders = if (captchaToken.isNotBlank()) mapOf("x-captcha-token" to captchaToken) else emptyMap(),
            )
            commitTokenResponse(signInResp, phone = trimmedPhone)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            LoginOutcome.Failure(error.message?.takeIf { it.isNotBlank() } ?: "登录失败")
        }
    }

    suspend fun startQrLogin(): GuangyaQrInit = withContext(Dispatchers.IO) {
        val resp = http.accountRequest(
            "/v1/auth/device/code",
            body = buildJsonObject {
                put("scope", "user")
                put("client_id", GuangyaConfig.CLIENT_ID)
            },
        )
        val deviceCode = JsonDeep.findString(resp, listOf("device_code", "deviceCode", "code"))
            ?: throw ApiException("响应缺少 device_code，无法生成二维码")
        val qrPayload = JsonDeep.findString(
            resp,
            listOf("verification_uri_complete", "verificationUriComplete", "qr_url", "qrcode", "qr_payload"),
        ) ?: run {
            val uri = JsonDeep.findString(resp, listOf("verification_uri", "verificationUri"))
                ?: throw ApiException("响应缺少二维码链接")
            val userCode = JsonDeep.findString(resp, listOf("user_code", "userCode")).orEmpty()
            if (userCode.isBlank()) uri else "$uri?user_code=$userCode"
        }
        val expiresIn = (JsonDeep.findInt(resp, listOf("expires_in", "expiresIn")) ?: 300).coerceIn(60, 1800)
        val interval = (JsonDeep.findInt(resp, listOf("interval")) ?: 5).coerceIn(2, 15)
        GuangyaQrInit(
            deviceCode = deviceCode,
            qrPayload = qrPayload,
            expiresInSec = expiresIn,
            intervalSec = interval,
        )
    }

    suspend fun pollQrLogin(deviceCode: String): GuangyaQrPollOutcome = withContext(Dispatchers.IO) {
        try {
            val resp = http.accountRequest(
                "/v1/auth/token",
                body = buildJsonObject {
                    put("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                    put("device_code", deviceCode)
                    put("client_id", GuangyaConfig.CLIENT_ID)
                },
            )
            val errCode = JsonDeep.findString(resp, listOf("error"))
            if (errCode != null) {
                return@withContext when (errCode) {
                    "authorization_pending" -> GuangyaQrPollOutcome.Pending
                    "slow_down" -> GuangyaQrPollOutcome.SlowDown
                    "expired_token", "access_denied" -> GuangyaQrPollOutcome.Expired(
                        JsonDeep.findString(resp, listOf("error_description")) ?: "二维码已过期，请刷新后重试",
                    )
                    else -> GuangyaQrPollOutcome.Failure(
                        JsonDeep.findString(resp, listOf("error_description", "message")) ?: errCode,
                    )
                }
            }
            when (val outcome = commitTokenResponse(resp)) {
                is LoginOutcome.Ok -> GuangyaQrPollOutcome.LoggedIn(credentials)
                is LoginOutcome.Failure -> GuangyaQrPollOutcome.Failure(outcome.message)
                is LoginOutcome.NeedVerify -> GuangyaQrPollOutcome.Failure("需要二次验证")
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: com.cloud123.app.data.remote.GuangyaAccountException) {
            val code = error.oauthError.lowercase()
            val msg = error.message.orEmpty().lowercase()
            when {
                code == "authorization_pending" || "authorization_pending" in msg -> GuangyaQrPollOutcome.Pending
                code == "slow_down" || "slow_down" in msg -> GuangyaQrPollOutcome.SlowDown
                code == "expired_token" || code == "access_denied" || "expired" in msg ->
                    GuangyaQrPollOutcome.Expired(error.message?.ifBlank { null } ?: "二维码已过期，请刷新后重试")
                else -> GuangyaQrPollOutcome.Failure(error.message?.ifBlank { null } ?: "扫码登录失败")
            }
        } catch (error: ApiException) {
            GuangyaQrPollOutcome.Failure(error.message?.ifBlank { null } ?: "扫码登录失败")
        } catch (error: Exception) {
            GuangyaQrPollOutcome.Failure(error.message ?: "扫码状态查询失败")
        }
    }

    internal suspend fun refreshAccessToken(): String? = sessionLock.withLock {
        val currentRefresh = credentials.refreshToken
        if (currentRefresh.isBlank()) {
            endSessionLocked()
            return@withLock null
        }
        return@withLock try {
            val resp = http.accountRequest(
                "/v1/auth/token",
                body = buildJsonObject {
                    put("client_id", GuangyaConfig.CLIENT_ID)
                    put("grant_type", "refresh_token")
                    put("refresh_token", currentRefresh)
                },
                extraHeaders = mapOf("x-action" to "401"),
                authenticated = false,
            )
            val newAccess = JsonDeep.findString(resp, listOf("access_token", "accessToken"))
            if (newAccess.isNullOrBlank()) {
                endSessionLocked()
                null
            } else {
                val newRefresh = JsonDeep.findString(resp, listOf("refresh_token", "refreshToken")) ?: currentRefresh
                val expiresIn = JsonDeep.findLong(resp, listOf("expires_in", "expiresIn")) ?: 7200L
                val updated = credentials.copy(
                    accessToken = newAccess,
                    refreshToken = newRefresh,
                    accessExpiresAt = System.currentTimeMillis() + expiresIn.coerceAtLeast(60L) * 1000L,
                )
                credentials = updated
                withContext(Dispatchers.IO) { store.save(updated) }
                newAccess
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            endSessionLocked()
            null
        }
    }

    private suspend fun commitTokenResponse(resp: JsonObject, phone: String = ""): LoginOutcome = sessionLock.withLock {
        val accessToken = JsonDeep.findString(resp, listOf("access_token", "accessToken", "token"))
            ?: return@withLock LoginOutcome.Failure("登录成功但未返回访问令牌")
        val refreshToken = JsonDeep.findString(resp, listOf("refresh_token", "refreshToken")).orEmpty()
        val expiresIn = JsonDeep.findLong(resp, listOf("expires_in", "expiresIn")) ?: (30L * 24 * 3600)
        val userId = JsonDeep.findString(resp, listOf("user_id", "userId", "uid", "sub")).orEmpty()
        val devId = deviceId()
        val saved = GuangyaCredentials(
            accessToken = accessToken,
            refreshToken = refreshToken,
            accessExpiresAt = System.currentTimeMillis() + expiresIn.coerceAtLeast(60L) * 1000L,
            loginUuid = UUID.randomUUID().toString(),
            deviceId = devId,
            cachedUserId = userId,
            cachedPhone = phone.ifBlank { JsonDeep.findString(resp, listOf("phone_number", "phone", "mobile")).orEmpty() },
        )
        credentials = saved
        exposedToken = saved.accessToken
        withContext(Dispatchers.IO) { store.save(saved) }
        _state.value = AuthState.LoggedIn(saved.toSession())
        LoginOutcome.Ok
    }

    private suspend fun endSessionLocked() {
        val devId = credentials.deviceId
        credentials = GuangyaCredentials(deviceId = devId)
        exposedToken = ""
        try {
            withContext(Dispatchers.IO) { store.clear() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            storageWarning.set("光鸭登录已退出，但设备上的凭证未能完全清除")
        } finally {
            _state.value = AuthState.LoggedOut
        }
    }

    override suspend fun logout() = sessionLock.withLock { endSessionLocked() }

    override fun currentTokenOrNull(): String? =
        exposedToken.takeIf { it.isNotBlank() && credentials.hasLogin() }

    override fun requireToken(): String = currentTokenOrNull() ?: throw AuthExpiredException("光鸭登录已过期")

    override fun loginUuid(): String = credentials.loginUuid

    override fun ensureCurrent(expectedToken: String) {
        if (!credentials.hasLogin() || exposedToken != expectedToken) {
            throw CancellationException("光鸭账号会话已变化")
        }
    }

    override suspend fun invalidate(expectedToken: String) {
        if (exposedToken != expectedToken) return
        val renewed = refreshAccessToken()
        if (renewed == null) {
            sessionLock.withLock {
                if (exposedToken == expectedToken) endSessionLocked()
            }
        }
    }

    override suspend fun watchExpiry(expected: Session) {
        while (credentials.hasLogin() && exposedToken == expected.token) {
            val now = System.currentTimeMillis()
            if (!expected.isValid(now)) {
                val renewed = refreshAccessToken()
                if (renewed == null) return
            }
            kotlinx.coroutines.delay(60_000L)
        }
    }
}
