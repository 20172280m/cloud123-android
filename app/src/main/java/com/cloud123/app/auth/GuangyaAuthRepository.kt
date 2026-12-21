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

private val CN_MOBILE_REGEX = Regex("^1\\d{10}$")
private val CN_86_MOBILE_REGEX = Regex("^\\+?86(1\\d{10})$")
private val CAPTCHA_VERIFY_URL_KEYS = listOf("verify_url", "verifyUrl", "url", "captcha_url", "captchaUrl")

/**
 * 规范化光鸭短信登录手机号。
 * 光鸭账号服务在 `/v1/shield/captcha/init` 与 `/v1/auth/signin` 中均对大陆手机号采用 `+86 <11位手机号>` 格式；
 * 若省略 `+86 ` 直接以纯 11 位数字提交 `username`，服务端会按 `meta.username` 校验从而与 `meta.phone_number` 冲突。
 */
internal fun normalizeGuangyaPhone(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val collapsed = trimmed.replace(Regex("\\s+"), "")
    CN_MOBILE_REGEX.matchEntire(collapsed)?.let { match ->
        return "+86 ${match.value}"
    }
    CN_86_MOBILE_REGEX.matchEntire(collapsed)?.let { match ->
        return "+86 ${match.groupValues[1]}"
    }
    return trimmed
}

internal fun signinCaptchaMeta(identifier: String): JsonObject = buildJsonObject {
    when {
        identifier.startsWith("+") -> put("phone_number", identifier)
        identifier.contains("@") -> put("email", identifier)
        else -> put("username", identifier)
    }
}

internal fun isGuangyaCaptchaError(error: Throwable): Boolean {
    val message = error.message.orEmpty().lowercase()
    return message.contains("captcha") ||
        message.contains("meta.") ||
        message.contains("init params")
}

private class NeedCaptchaException(val verifyUrl: String) : Exception()

internal suspend fun executeGuangyaSmsSend(
    phone: String,
    captchaTokenOverride: String? = null,
    deviceId: suspend () -> String,
    request: suspend (path: String, body: JsonObject, extraHeaders: Map<String, String>) -> JsonObject,
): GuangyaSmsSendOutcome {
    val normalizedPhone = normalizeGuangyaPhone(phone)
    if (normalizedPhone.isEmpty()) return GuangyaSmsSendOutcome.Failure("请输入手机号")
    return try {
        val devId = deviceId()
        val initBody = buildJsonObject {
            put("client_id", GuangyaConfig.CLIENT_ID)
            put("action", "POST:/v1/auth/verification")
            put("device_id", devId)
            put("meta", buildJsonObject { put("phone_number", normalizedPhone) })
            if (!captchaTokenOverride.isNullOrBlank()) {
                put("captcha_token", captchaTokenOverride.trim())
            }
        }
        val initResp = request("/v1/shield/captcha/init", initBody, emptyMap())
        val captcha = JsonDeep.findString(initResp, listOf("captcha_token", "captchaToken"))
        if (captcha.isNullOrBlank()) {
            val verifyUrl = JsonDeep.findString(initResp, CAPTCHA_VERIFY_URL_KEYS)
            if (!verifyUrl.isNullOrBlank()) {
                return GuangyaSmsSendOutcome.NeedCaptcha(verifyUrl)
            }
            return GuangyaSmsSendOutcome.Failure("安全验证初始化失败，请重试")
        }
        val sendResp = request(
            "/v1/auth/verification",
            buildJsonObject {
                put("phone_number", normalizedPhone)
                put("target", "ANY")
                put("client_id", GuangyaConfig.CLIENT_ID)
            },
            mapOf("x-captcha-token" to captcha),
        )
        val verificationId = JsonDeep.findString(
            sendResp,
            listOf("verification_id", "verificationId", "id"),
        ) ?: return GuangyaSmsSendOutcome.Failure("发送验证码失败，未返回验证标识")
        val isUser = JsonDeep.findBoolean(sendResp, listOf("is_user", "isUser")) ?: true
        GuangyaSmsSendOutcome.Sent(
            verificationId = verificationId,
            captchaToken = captcha,
            isUser = isUser,
        )
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Exception) {
        GuangyaSmsSendOutcome.Failure(error.message?.takeIf { it.isNotBlank() } ?: "发送验证码失败")
    }
}

internal suspend fun executeGuangyaSmsSignIn(
    phone: String,
    verificationId: String,
    code: String,
    captchaToken: String,
    isUser: Boolean = true,
    deviceId: suspend () -> String,
    request: suspend (path: String, body: JsonObject, extraHeaders: Map<String, String>) -> JsonObject,
    onCommit: suspend (resp: JsonObject, normalizedPhone: String) -> LoginOutcome,
): LoginOutcome {
    val normalizedPhone = normalizeGuangyaPhone(phone)
    val trimmedCode = code.trim()
    if (normalizedPhone.isEmpty() || verificationId.isBlank() || trimmedCode.isEmpty()) {
        return LoginOutcome.Failure("请先获取验证码并填写完整")
    }
    return try {
        val verifyResp = request(
            "/v1/auth/verification/verify",
            buildJsonObject {
                put("verification_id", verificationId)
                put("verification_code", trimmedCode)
                put("client_id", GuangyaConfig.CLIENT_ID)
            },
            emptyMap(),
        )
        val verificationToken = JsonDeep.findString(
            verifyResp,
            listOf("verification_token", "verificationToken", "token"),
        ) ?: return LoginOutcome.Failure("验证码校验失败，请重试")

        val endpoint = if (isUser) "/v1/auth/signin" else "/v1/auth/signup"
        val authBody = buildJsonObject {
            put("verification_code", trimmedCode)
            put("verification_token", verificationToken)
            put(if (isUser) "username" else "phone_number", normalizedPhone)
            put("client_id", GuangyaConfig.CLIENT_ID)
        }

        suspend fun submitWithCaptcha(token: String): JsonObject = request(
            endpoint,
            authBody,
            if (token.isNotBlank()) mapOf("x-captcha-token" to token) else emptyMap(),
        )

        suspend fun initSignInCaptcha(previousToken: String): Result<String> {
            val initBody = buildJsonObject {
                put("client_id", GuangyaConfig.CLIENT_ID)
                put("action", "POST:$endpoint")
                put("device_id", deviceId())
                put(
                    "meta",
                    if (isUser) signinCaptchaMeta(normalizedPhone) else buildJsonObject { put("phone_number", normalizedPhone) },
                )
                if (previousToken.isNotBlank()) {
                    put("captcha_token", previousToken)
                }
            }
            val initResp = request("/v1/shield/captcha/init", initBody, emptyMap())
            val fresh = JsonDeep.findString(initResp, listOf("captcha_token", "captchaToken"))
            if (!fresh.isNullOrBlank()) return Result.success(fresh)
            val verifyUrl = JsonDeep.findString(initResp, CAPTCHA_VERIFY_URL_KEYS)
            return if (!verifyUrl.isNullOrBlank()) {
                Result.failure(NeedCaptchaException(verifyUrl))
            } else {
                Result.failure(IllegalStateException("安全验证初始化失败，请重试"))
            }
        }

        val resp = try {
            val initialToken = captchaToken.trim()
            if (initialToken.isNotBlank()) {
                submitWithCaptcha(initialToken)
            } else {
                val freshToken = initSignInCaptcha("").getOrElse { err ->
                    if (err is NeedCaptchaException) return LoginOutcome.NeedVerify(err.verifyUrl)
                    return LoginOutcome.Failure(err.message ?: "安全验证初始化失败，请重试")
                }
                submitWithCaptcha(freshToken)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            if (!isGuangyaCaptchaError(error)) throw error
            val freshToken = initSignInCaptcha(captchaToken.trim()).getOrElse { err ->
                if (err is NeedCaptchaException) return LoginOutcome.NeedVerify(err.verifyUrl)
                return LoginOutcome.Failure(err.message ?: "安全验证初始化失败，请重试")
            }
            submitWithCaptcha(freshToken)
        }
        onCommit(resp, normalizedPhone)
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Exception) {
        LoginOutcome.Failure(error.message?.takeIf { it.isNotBlank() } ?: "登录失败")
    }
}

sealed interface GuangyaSmsSendOutcome {
    data class Sent(
        val verificationId: String,
        val captchaToken: String,
        val isUser: Boolean = true,
    ) : GuangyaSmsSendOutcome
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
    private val store: GuangyaSessionPersistence,
    private val http: GuangyaHttpClient,
) : AuthGateway {
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    override val state: StateFlow<AuthState> = _state.asStateFlow()

    private val _credentialsState = MutableStateFlow(GuangyaCredentials())
    val credentialsState: StateFlow<GuangyaCredentials> = _credentialsState.asStateFlow()

    private val sessionLock = Mutex()
    private val storageWarning = java.util.concurrent.atomic.AtomicReference<String?>(null)

    @Volatile
    private var credentials: GuangyaCredentials = GuangyaCredentials()

    @Volatile
    private var exposedToken: String = ""

    fun currentCredentials(): GuangyaCredentials = credentials

    init {
        http.tokenProvider = { credentials.accessToken }
        http.refreshTokenHandler = { failedToken -> refreshAccessToken(failedToken) }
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
            _credentialsState.value = normalized
            exposedToken = normalized.accessToken
            _state.value = AuthState.LoggedIn(normalized.toSession())
        } else {
            val cleared = loaded.copy(accessToken = "", refreshToken = "", accessExpiresAt = 0L, loginUuid = "")
            credentials = cleared
            _credentialsState.value = cleared
            exposedToken = ""
            if (loaded.accessToken.isNotBlank()) {
                runCatching { withContext(Dispatchers.IO) { store.clear() } }
            }
            _state.value = AuthState.LoggedOut
        }
    }

    suspend fun sendSmsCode(phone: String, captchaTokenOverride: String? = null): GuangyaSmsSendOutcome =
        withContext(Dispatchers.IO) {
            executeGuangyaSmsSend(
                phone = phone,
                captchaTokenOverride = captchaTokenOverride,
                deviceId = ::deviceId,
                request = { path, body, extraHeaders ->
                    http.accountRequest(path, body = body, extraHeaders = extraHeaders)
                },
            )
        }

    suspend fun signInWithSms(
        phone: String,
        verificationId: String,
        code: String,
        captchaToken: String,
        isUser: Boolean = true,
    ): LoginOutcome = withContext(Dispatchers.IO) {
        executeGuangyaSmsSignIn(
            phone = phone,
            verificationId = verificationId,
            code = code,
            captchaToken = captchaToken,
            isUser = isUser,
            deviceId = ::deviceId,
            request = { path, body, extraHeaders ->
                http.accountRequest(path, body = body, extraHeaders = extraHeaders)
            },
            onCommit = { resp, normalizedPhone ->
                commitTokenResponse(resp, phone = normalizedPhone)
            },
        )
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

    private suspend fun requestRefreshLocked(currentRefresh: String): GuangyaCredentials {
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
            ?: throw ApiException("刷新令牌未返回有效 access_token")
        val newRefresh = JsonDeep.findString(resp, listOf("refresh_token", "refreshToken")) ?: currentRefresh
        val expiresIn = JsonDeep.findLong(resp, listOf("expires_in", "expiresIn")) ?: 7200L
        return credentials.copy(
            accessToken = newAccess,
            refreshToken = newRefresh,
            accessExpiresAt = System.currentTimeMillis() + expiresIn.coerceAtLeast(60L) * 1000L,
        )
    }

    internal suspend fun refreshAccessToken(failedToken: String? = null): String? = sessionLock.withLock {
        val currentToken = credentials.accessToken
        if (!failedToken.isNullOrBlank() && currentToken.isNotBlank() && currentToken != failedToken) {
            return@withLock currentToken
        }
        val currentRefresh = credentials.refreshToken
        if (currentRefresh.isBlank()) {
            endSessionLocked()
            return@withLock null
        }
        return@withLock try {
            val updated = requestRefreshLocked(currentRefresh).let { base ->
                if (base.loginUuid.isBlank()) base.copy(loginUuid = UUID.randomUUID().toString()) else base
            }
            credentials = updated
            exposedToken = updated.accessToken
            _credentialsState.value = updated
            withContext(Dispatchers.IO) { store.save(updated) }
            _state.value = AuthState.LoggedIn(updated.toSession())
            updated.accessToken
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: com.cloud123.app.data.remote.GuangyaAccountException) {
            val oauthCode = error.oauthError.lowercase()
            val explicitAuthFailure = error.httpStatus == 400 ||
                error.httpStatus == 401 ||
                oauthCode in setOf("invalid_grant", "invalid_token", "invalid_client", "unauthorized_client", "access_denied")
            if (explicitAuthFailure) {
                endSessionLocked()
            }
            null
        } catch (_: Exception) {
            // Preserve session on transient network / 5xx failures.
            null
        }
    }

    /** 手动续期（Token 管理页触发）：保留当前状态并返回详细错误原因，不在瞬断时直接清空。 */
    suspend fun refreshSessionNow(): Result<GuangyaCredentials> = sessionLock.withLock {
        val currentRefresh = credentials.refreshToken.trim()
        if (currentRefresh.isBlank()) {
            return@withLock Result.failure(IllegalStateException("当前未保存 Refresh Token，无法自动续期"))
        }
        return@withLock try {
            val updated = requestRefreshLocked(currentRefresh).let { base ->
                if (base.loginUuid.isBlank()) base.copy(loginUuid = UUID.randomUUID().toString()) else base
            }
            credentials = updated
            exposedToken = updated.accessToken
            _credentialsState.value = updated
            withContext(Dispatchers.IO) { store.save(updated) }
            _state.value = AuthState.LoggedIn(updated.toSession())
            Result.success(updated)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /** 通过手动输入的 access_token / refresh_token 登录或替换当前光鸭凭证。 */
    suspend fun importTokenCredentials(
        accessToken: String,
        refreshToken: String = "",
        expiresAtMillis: Long? = null,
        deviceId: String = "",
        userId: String = "",
        phone: String = "",
        beforeCommit: suspend () -> Unit = {},
    ): Result<GuangyaCredentials> = sessionLock.withLock {
        var cleanAccess = accessToken.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
        var cleanRefresh = refreshToken.trim()
        if (cleanAccess.isBlank() && cleanRefresh.isBlank()) {
            return@withLock Result.failure(IllegalArgumentException("请至少填写 access_token 或 refresh_token"))
        }
        return@withLock try {
            val devId = deviceId.trim().ifBlank { deviceId() }
            var resolvedExpiry = expiresAtMillis ?: parseJwtExpiryMillis(cleanAccess) ?: 0L
            if (cleanAccess.isBlank() && cleanRefresh.isNotBlank()) {
                val exchanged = requestRefreshLocked(cleanRefresh)
                cleanAccess = exchanged.accessToken
                cleanRefresh = exchanged.refreshToken
                resolvedExpiry = exchanged.accessExpiresAt
            }
            if (resolvedExpiry <= 0L) {
                resolvedExpiry = System.currentTimeMillis() + if (cleanRefresh.isNotBlank()) 7200_000L else 30L * 24 * 3600 * 1000L
            }
            val saved = GuangyaCredentials(
                accessToken = cleanAccess,
                refreshToken = cleanRefresh,
                accessExpiresAt = resolvedExpiry,
                loginUuid = UUID.randomUUID().toString(),
                deviceId = devId,
                cachedUserId = userId.trim(),
                cachedPhone = phone.trim(),
            )
            if (!saved.hasLogin()) {
                return@withLock Result.failure(IllegalArgumentException("导入的光鸭 Token 已过期，请提供 refresh_token 或更新 access_token"))
            }
            beforeCommit()
            credentials = saved
            exposedToken = saved.accessToken
            _credentialsState.value = saved
            withContext(Dispatchers.IO) { store.save(saved) }
            _state.value = AuthState.LoggedIn(saved.toSession())
            Result.success(saved)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun updateCachedIdentity(userId: String, phone: String) = sessionLock.withLock {
        if (!credentials.hasLogin()) return@withLock
        val updated = credentials.copy(
            cachedUserId = userId.ifBlank { credentials.cachedUserId },
            cachedPhone = phone.ifBlank { credentials.cachedPhone },
        )
        if (updated != credentials) {
            credentials = updated
            _credentialsState.value = updated
            runCatching { withContext(Dispatchers.IO) { store.save(updated) } }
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
        _credentialsState.value = saved
        withContext(Dispatchers.IO) { store.save(saved) }
        _state.value = AuthState.LoggedIn(saved.toSession())
        LoginOutcome.Ok
    }

    private suspend fun endSessionLocked() {
        val devId = credentials.deviceId
        val empty = GuangyaCredentials(deviceId = devId)
        credentials = empty
        _credentialsState.value = empty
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
        val renewed = refreshAccessToken(expectedToken)
        if (renewed == null) {
            sessionLock.withLock {
                if (exposedToken == expectedToken && credentials.refreshToken.isBlank()) endSessionLocked()
            }
        }
    }

    override suspend fun watchExpiry(expected: Session) {
        while (credentials.hasLogin() && exposedToken == expected.token) {
            val now = System.currentTimeMillis()
            if (!expected.isValid(now)) {
                val renewed = refreshAccessToken(expected.token)
                if (renewed == null) return
            }
            kotlinx.coroutines.delay(60_000L)
        }
    }
}
