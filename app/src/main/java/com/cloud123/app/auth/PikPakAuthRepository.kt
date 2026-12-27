package com.cloud123.app.auth

import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.PikPakConfig
import com.cloud123.app.core.Session as AppSession
import com.cloud123.app.data.pikpak.PikPakMappers
import io.github.nihildigit.pikpak.AuthClientProfile
import io.github.nihildigit.pikpak.DEFAULT_OAUTH_SCOPE
import io.github.nihildigit.pikpak.DeviceAuthorization
import io.github.nihildigit.pikpak.DeviceAuthorizationException
import io.github.nihildigit.pikpak.DevicePollResult
import io.github.nihildigit.pikpak.InMemorySessionStore
import io.github.nihildigit.pikpak.PikPakClient
import io.github.nihildigit.pikpak.Session as SdkSession
import io.github.nihildigit.pikpak.getQuota
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

sealed interface PikPakDevicePollOutcome {
    data object Waiting : PikPakDevicePollOutcome
    data class SlowDown(val nextIntervalSeconds: Long) : PikPakDevicePollOutcome
    data class LoggedIn(val session: SdkSession) : PikPakDevicePollOutcome
    data class Expired(val message: String) : PikPakDevicePollOutcome
    data class Failure(val message: String) : PikPakDevicePollOutcome
}

/**
 * PikPak 认证仓库（100% 复用 pikpak-kotlin SDK）：
 * 1) 邮箱/手机号 + 密码登录（仅用于一次性登录，不在本地或常驻 client 保存明文密码）；
 * 2) RFC 8628 浏览器 / Google 设备授权登录（startDeviceAuthorization + pollDeviceAuthorization）；
 * 3) Token / Refresh Token 导入登录。
 */
class PikPakAuthRepository(
    val store: PikPakSessionStore,
) : AuthGateway {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ ->
            // 防止 SDK sessionFlow / 登录回调中的未捕获异常直接闪退整个进程
        },
    )
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    override val state: StateFlow<AuthState> = _state.asStateFlow()

    private val lock = Mutex()
    @Volatile private var storageWarning: String? = null
    @Volatile private var cachedSdkSession: SdkSession? = null
    @Volatile private var activeClient: PikPakClient? = null

    /** 返回当前持有的 PikPakClient 实例；SDK 内置自动刷新 access_token 与 captcha 重试。 */
    fun client(): PikPakClient {
        activeClient?.let { return it }
        return synchronized(this) {
            activeClient ?: buildClient().also { activeClient = it }
        }
    }

    private fun buildClient(): PikPakClient {
        val deviceId = store.ensureDeviceId()
        return PikPakClient(
            account = PikPakConfig.ACTIVE_ACCOUNT_KEY,
            passwordSupplier = null,
            sessionStore = store,
            explicitDeviceId = deviceId,
            authProfile = AuthClientProfile.AndroidDefault,
        ).also { cli ->
            cli.onInteractiveLoginRequired = {
                val token = currentTokenOrNull()
                if (token != null) {
                    scope.launch { invalidate(token) }
                }
            }
            scope.launch {
                cli.sessionFlow.collect { updated ->
                    if (updated != null && updated.accessToken.isNotBlank()) {
                        cachedSdkSession = updated
                        val appSession = store.toAppSession(updated)
                        if (_state.value is AuthState.LoggedIn) {
                            _state.value = AuthState.LoggedIn(appSession)
                        }
                    }
                }
            }
        }
    }

    private fun replaceClientLocked() {
        val old = activeClient
        activeClient = null
        old?.close()
    }

    override fun takeStorageWarning(): String? {
        val w = storageWarning
        storageWarning = null
        return w
    }

    override suspend fun restore() {
        val loaded = try {
            store.load(PikPakConfig.ACTIVE_ACCOUNT_KEY)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            storageWarning = "读取 PikPak 登录状态失败，请重新登录"
            null
        }
        lock.withLock {
            if (loaded != null && (loaded.accessToken.isNotBlank() || loaded.refreshToken.isNotBlank())) {
                cachedSdkSession = loaded
                _state.value = AuthState.LoggedIn(store.toAppSession(loaded))
                // 预热 SDK 内存会话，确保无需重新密码登录
                runCatching { client() }
            } else {
                cachedSdkSession = null
                _state.value = AuthState.LoggedOut
            }
        }
    }

    fun currentSdkSessionOrNull(): SdkSession? =
        clientOrNull()?.currentSession ?: cachedSdkSession ?: store.loadSessionSync()

    private fun clientOrNull(): PikPakClient? = synchronized(this) { activeClient }

    fun currentAccountLabel(): String = store.loadAccountLabel()

    fun currentDeviceId(): String =
        currentSdkSessionOrNull()?.deviceId?.takeIf { it.isNotBlank() } ?: store.ensureDeviceId()

    override fun currentTokenOrNull(): String? {
        val s = currentSdkSessionOrNull() ?: return null
        val stable = s.refreshToken.ifBlank { s.accessToken }
        return stable.takeIf { it.isNotBlank() }
    }

    override fun requireToken(): String =
        currentTokenOrNull() ?: throw AuthExpiredException("请先登录 PikPak")

    override fun loginUuid(): String = store.loadLoginUuid()

    override fun ensureCurrent(expectedToken: String) {
        val actual = currentTokenOrNull() ?: throw AuthExpiredException("请先登录 PikPak")
        if (actual != expectedToken) throw AuthExpiredException("PikPak 登录会话已变更")
    }

    override suspend fun invalidate(expectedToken: String) {
        lock.withLock {
            val actual = currentTokenOrNull() ?: return
            if (actual != expectedToken) return
            cachedSdkSession = null
            runCatching { clientOrNull()?.logout() }
            store.clear(PikPakConfig.ACTIVE_ACCOUNT_KEY)
            replaceClientLocked()
            _state.value = AuthState.LoggedOut
        }
    }

    override suspend fun watchExpiry(expected: AppSession) {
        // SDK 自动使用 refresh_token 续期；仅在 onInteractiveLoginRequired 回调时退出。
    }

    override suspend fun logout() {
        lock.withLock {
            cachedSdkSession = null
            runCatching { clientOrNull()?.logout() }
            store.clear(PikPakConfig.ACTIVE_ACCOUNT_KEY)
            replaceClientLocked()
            _state.value = AuthState.LoggedOut
        }
    }

    /** 账号密码登录：使用临时客户端完成认证后丢弃密码，不落盘明文密码。 */
    suspend fun loginWithPassword(account: String, password: String): LoginOutcome = withContext(Dispatchers.IO) {
        val cleanAccount = account.trim()
        if (cleanAccount.isEmpty() || password.isEmpty()) {
            return@withContext LoginOutcome.Failure("请输入 PikPak 账号（邮箱/手机号）和密码")
        }
        val deviceId = store.ensureDeviceId()
        val tempStore = InMemorySessionStore()
        val tempClient = PikPakClient(
            account = PikPakConfig.ACTIVE_ACCOUNT_KEY,
            password = password,
            sessionStore = tempStore,
            loginUsername = cleanAccount,
            explicitDeviceId = deviceId,
            authProfile = AuthClientProfile.AndroidDefault,
        )
        try {
            val sdkSession = tempClient.login()
            commitSdkSession(sdkSession, label = cleanAccount)
            LoginOutcome.Ok
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            LoginOutcome.Failure(PikPakMappers.friendlyError(error))
        } finally {
            tempClient.close()
        }
    }

    /** 发起 RFC 8628 设备授权（返回官方浏览器确认 URL 与 Google 授权跳转 URL）。 */
    suspend fun startDeviceAuthorization(): Result<DeviceAuthorization> = withContext(Dispatchers.IO) {
        try {
            val auth = client().startDeviceAuthorization(
                scope = DEFAULT_OAUTH_SCOPE,
                platformName = PikPakConfig.APP_PLATFORM_NAME,
                deviceId = store.ensureDeviceId(),
            )
            Result.success(auth)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Result.failure(Exception(PikPakMappers.friendlyError(error), error))
        }
    }

    /** 单步轮询设备授权状态；授权成功后自动落盘并切换为已登录态。 */
    suspend fun pollDeviceAuthorization(authorization: DeviceAuthorization): PikPakDevicePollOutcome =
        withContext(Dispatchers.IO) {
            try {
                when (val result = client().pollDeviceAuthorization(authorization, commit = true)) {
                    DevicePollResult.Pending -> PikPakDevicePollOutcome.Waiting
                    is DevicePollResult.SlowDown ->
                        PikPakDevicePollOutcome.SlowDown(result.recommendedIntervalSeconds)
                    is DevicePollResult.Authorized -> {
                        commitSdkSession(result.session, label = store.loadAccountLabel())
                        PikPakDevicePollOutcome.LoggedIn(result.session)
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: DeviceAuthorizationException) {
                PikPakDevicePollOutcome.Expired(PikPakMappers.friendlyError(error))
            } catch (error: Exception) {
                PikPakDevicePollOutcome.Failure(PikPakMappers.friendlyError(error))
            }
        }

    /** 立即强制验证/刷新当前会话（用 getQuota 触发 SDK 必要的 token 刷新与验证码握手）。 */
    suspend fun refreshSessionNow(): Result<SdkSession> = withContext(Dispatchers.IO) {
        val prev = currentSdkSessionOrNull()
            ?: return@withContext Result.failure(IllegalStateException("当前未登录 PikPak"))
        try {
            // 将 expiresAt 临时回退到 0 以促使 SDK 在下一次请求前走 refresh_token 刷新
            val expiredForRefresh = prev.copy(expiresAt = 0L)
            store.save(PikPakConfig.ACTIVE_ACCOUNT_KEY, expiredForRefresh)
            lock.withLock { replaceClientLocked() }
            val cli = client()
            val refreshed = cli.login()
            cli.getQuota()
            cachedSdkSession = refreshed
            store.save(PikPakConfig.ACTIVE_ACCOUNT_KEY, refreshed)
            _state.value = AuthState.LoggedIn(store.toAppSession(refreshed))
            Result.success(refreshed)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            // 若刷新失败，恢复原 session 避免无谓丢失未失效 access_token
            runCatching { store.save(PikPakConfig.ACTIVE_ACCOUNT_KEY, prev) }
            Result.failure(Exception(PikPakMappers.friendlyError(error), error))
        }
    }

    /** 通过导入的 access_token / refresh_token 登录并在线校验。 */
    suspend fun importTokenCredentials(
        accessToken: String,
        refreshToken: String,
        expiresAtMillis: Long?,
        deviceId: String = "",
        userId: String = "",
        label: String = "",
        beforeCommit: suspend () -> Unit = {},
    ): Result<SdkSession> = withContext(Dispatchers.IO) {
        val cleanAccess = accessToken.trim()
        val cleanRefresh = refreshToken.trim()
        if (cleanAccess.isEmpty() && cleanRefresh.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("请提供有效的 Access Token 或 Refresh Token"))
        }
        val resolvedDeviceId = deviceId.trim().ifBlank { store.ensureDeviceId() }
        val resolvedSub = userId.trim().ifBlank { extractJwtSub(cleanAccess) }
        val resolvedExpiresAtSec = when {
            cleanAccess.isEmpty() -> 0L
            expiresAtMillis != null && expiresAtMillis > 0L ->
                if (expiresAtMillis > 9_999_999_999L) expiresAtMillis / 1000L else expiresAtMillis
            else -> (System.currentTimeMillis() / 1000L) + 3600L
        }
        val candidate = SdkSession(
            accessToken = cleanAccess,
            refreshToken = cleanRefresh,
            sub = resolvedSub,
            expiresAt = resolvedExpiresAtSec,
            profileId = AuthClientProfile.ANDROID_DEFAULT_ID,
            deviceId = resolvedDeviceId,
            scope = DEFAULT_OAUTH_SCOPE,
        )
        val tempStore = InMemorySessionStore().apply {
            save(PikPakConfig.ACTIVE_ACCOUNT_KEY, candidate)
        }
        val tempClient = PikPakClient(
            account = PikPakConfig.ACTIVE_ACCOUNT_KEY,
            passwordSupplier = null,
            sessionStore = tempStore,
            explicitDeviceId = resolvedDeviceId,
            authProfile = AuthClientProfile.AndroidDefault,
        )
        try {
            val verifiedSession = tempClient.login()
            tempClient.getQuota()
            beforeCommit()
            commitSdkSession(verifiedSession, label = label)
            Result.success(verifiedSession)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Result.failure(Exception(PikPakMappers.friendlyError(error), error))
        } finally {
            tempClient.close()
        }
    }

    private suspend fun commitSdkSession(sdkSession: SdkSession, label: String) {
        lock.withLock {
            store.ensureLoginUuid(forceNew = true)
            store.save(PikPakConfig.ACTIVE_ACCOUNT_KEY, sdkSession)
            if (label.isNotBlank()) store.saveAccountLabel(label)
            cachedSdkSession = sdkSession
            replaceClientLocked()
            _state.value = AuthState.LoggedIn(store.toAppSession(sdkSession))
            // 预初始化新客户端使其读取最新持久化会话
            runCatching { client() }
        }
    }

    private fun extractJwtSub(jwt: String): String {
        val parts = jwt.trim().split('.')
        if (parts.size != 3 || parts[1].isBlank()) return ""
        return runCatching {
            val payload = parts[1].replace('-', '+').replace('_', '/')
            val padded = payload + "=".repeat((4 - payload.length % 4) % 4)
            val decoded = String(Base64.getDecoder().decode(padded), Charsets.UTF_8)
            val obj = json.parseToJsonElement(decoded) as? JsonObject ?: return ""
            obj["sub"]?.jsonPrimitive?.contentOrNull.orEmpty()
        }.getOrDefault("")
    }
}
