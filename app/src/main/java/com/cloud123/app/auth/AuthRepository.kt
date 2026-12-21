package com.cloud123.app.auth

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.ApiSigner
import com.cloud123.app.core.AppConfig
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.DeviceIdentity
import com.cloud123.app.core.Http
import com.cloud123.app.core.CancellableHttp
import com.cloud123.app.data.BoundedInput
import kotlinx.coroutines.ensureActive
import com.cloud123.app.core.Session
import com.cloud123.app.core.SessionPersistence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.UUID

sealed interface LoginOutcome {
    data object Ok : LoginOutcome
    data class NeedVerify(val passport: String) : LoginOutcome
    data class Failure(val message: String) : LoginOutcome
}

sealed interface AuthState {
    data object Loading : AuthState
    data object LoggedOut : AuthState
    data class LoggedIn(val session: Session) : AuthState
}

/**
 * 登录态门面：默认官方 Android 原生登录（api.123278.com/api + Android 签名与设备头），token 直接作 Bearer。
 * 网页登录口径（user.123pan.cn 登录中心）保留作备份，AppConfig.USE_WEB_API_BACKUP=true 时启用。
 */
class AuthRepository(private val store: SessionPersistence) : AuthGateway {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    override val state: StateFlow<AuthState> = _state.asStateFlow()

    @Volatile
    private var session: Session = Session("", 0)
    private val sessionLock = Mutex()

    private val storageWarning = java.util.concurrent.atomic.AtomicReference<String?>(null)
    override fun takeStorageWarning(): String? = storageWarning.getAndSet(null)

    override suspend fun restore() = sessionLock.withLock {
        // Activity 重建不重复从磁盘读取已被撤销的会话。
        if (_state.value != AuthState.Loading) return@withLock
        val loaded = try {
            withContext(Dispatchers.IO) { store.load() }
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            storageWarning.set("无法读取登录信息，请检查设备存储后重新登录")
            Session("", 0)
        }
        val valid = loaded.isValid()
        session = if (valid) loaded else Session("", 0)
        // Only a complete stored session (with loginUuid) is wiped from disk when expired.
        // A legacy token-only record is ignored in memory but left untouched on disk.
        if (!valid && loaded.loginUuid.isNotEmpty()) {
            try {
                withContext(Dispatchers.IO) { store.clear() }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                storageWarning.set("已忽略失效登录凭证，但设备上的旧信息未能清除")
            }
        }
        _state.value = if (session.token.isNotEmpty()) AuthState.LoggedIn(session) else AuthState.LoggedOut
    }

    suspend fun login(passport: String, password: String): LoginOutcome = withContext(Dispatchers.IO) {
        val account = passport.trim()
        if (account.isEmpty() || password.isEmpty()) return@withContext LoginOutcome.Failure("请输入账号和密码")
        try {
            // 默认 Android 原生登录：手机号 passport + type=1；邮箱 mail + type=2 + operateType=2。
            // 备份网页口径：手机号与邮箱统一 passport 字段，不带 type/gray（已实测口径）。
            val body = if (AppConfig.USE_WEB_API_BACKUP) {
                buildJsonObject {
                    put("passport", account)
                    put("password", password)
                    put("remember", true)
                    put("verifyType", 0)
                }
            } else if (account.contains('@')) {
                buildJsonObject {
                    put("mail", account)
                    put("password", password)
                    put("type", 2)
                    put("operateType", 2)
                    put("remember", true)
                    put("gray", true)
                }
            } else {
                buildJsonObject {
                    put("passport", account)
                    put("password", password)
                    put("type", 1)
                    put("remember", true)
                    put("gray", true)
                }
            }
            val root = postLogin("/user/sign_in", body)
            parseLoginOutcome(root, account)
        } catch (error: kotlinx.coroutines.CancellationException) { throw error
        } catch (error: Exception) {
            LoginOutcome.Failure(error.message ?: "网络异常，请稍后重试")
        }
    }

    /** 登录安全验证发短信：默认 Android 业务宿主带签名（备份开关开时走登录中心），operation=15。 */
    suspend fun sendLoginSmsCode(passport: String, captcha: String): Unit = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("operation", 15)
            put("passport", passport)
            put("platformAttr", "web")
            put("captcha", captcha)
            put("sceneId", "unts8f61")
        }
        val root = postLogin("/user/get_vCodeV2", body)
        val code = root["code"]?.jsonPrimitive?.intOrNull ?: throw ApiException("验证接口未返回有效状态，请重试")
        if (code == 0 || code == 200) return@withContext
        val message = root["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (code == 11003) throw ApiException("安全校验未通过，请重试", code)
        throw ApiException(message.ifEmpty { "发送验证码失败（$code）" }, code)
    }

    /** 登录安全验证校验短信：GET /v_code/check，operation=15。 */
    suspend fun checkLoginSmsCode(passport: String, vCode: String): Unit = withContext(Dispatchers.IO) {
        val query = "operation=15&passport=${URLEncoder.encode(passport, "UTF-8")}" +
            "&vCode=${URLEncoder.encode(vCode, "UTF-8")}&verifyType=0"
        val root = getLogin("/v_code/check", query)
        val code = root["code"]?.jsonPrimitive?.intOrNull ?: throw ApiException("验证接口未返回有效状态，请重试")
        if (code == 0 || code == 200) return@withContext
        val message = root["message"]?.jsonPrimitive?.contentOrNull.orEmpty()
        if (code == 5002) throw ApiException("验证码错误，请重新输入", code)
        throw ApiException(message.ifEmpty { "验证失败（$code）" }, code)
    }

    /** 安全验证通过后的重试：手机号 type=3 验证码登录，不再携带密码。 */
    suspend fun loginWithVCode(passport: String, vCode: String): LoginOutcome = withContext(Dispatchers.IO) {
        val account = passport.trim()
        val codeValue = vCode.trim()
        if (account.isEmpty() || codeValue.isEmpty()) {
            return@withContext LoginOutcome.Failure("请输入短信验证码")
        }
        if (account.contains('@')) {
            return@withContext LoginOutcome.Failure("邮箱账号暂不支持短信安全验证，请使用官方 App 完成验证后重试")
        }
        try {
            val body = buildJsonObject {
                put("passport", account)
                put("v_code", codeValue)
                put("type", 3)
                put("remember", true)
                put("gray", true)
            }
            val root = postLogin("/user/sign_in", body)
            when (val outcome = parseLoginOutcome(root, account)) {
                is LoginOutcome.NeedVerify ->
                    LoginOutcome.Failure("安全验证未通过，请重新获取验证码")
                else -> outcome
            }
        } catch (error: kotlinx.coroutines.CancellationException) { throw error
        } catch (error: Exception) {
            LoginOutcome.Failure(error.message ?: "网络异常，请稍后重试")
        }
    }

    private suspend fun endSession() {
        session = Session("", 0)
        try {
            store.clear()
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            storageWarning.set("本次登录已退出，但设备上的登录信息未能清除，请检查存储后重新登录")
        } finally {
            _state.value = AuthState.LoggedOut
        }
    }

    override suspend fun logout() = sessionLock.withLock { endSession() }

    /** 界面第一次组合时，也可能正赶上本地会话到期。 */
    override fun currentTokenOrNull(): String? = session.takeIf { it.isValid() }?.token

    override fun requireToken(): String = currentTokenOrNull() ?: throw AuthExpiredException()

    /** 用同一会话对象核对，防止旧计时器影响重登。允许设备休眠或系统时间改变。 */
    override suspend fun watchExpiry(expected: Session) {
        while (session === expected) {
            val now = System.currentTimeMillis()
            if (!expected.isValid(now)) {
                sessionLock.withLock {
                    if (session === expected && !expected.isValid()) endSession()
                }
                return
            }
            kotlinx.coroutines.delay((expected.expiresAt - now).coerceIn(1L, 60_000L))
        }
    }

    /** 旧请求的401只撤销它使用的会话，不能把后来登录的新账号踢下线。 */
    override suspend fun invalidate(expectedToken: String) = sessionLock.withLock {
        if (session.token == expectedToken) endSession()
    }

    override fun ensureCurrent(expectedToken: String) {
        if (session.token != expectedToken) throw kotlinx.coroutines.CancellationException("请求所属登录会话已变化")
    }

    /** 业务请求带 loginuuid 头（鸿蒙口径）；旧会话无此字段时返回空串不带头。 */
    override fun loginUuid(): String = session.loginUuid

    fun currentSessionSnapshot(): Session = session

    suspend fun importToken(
        accessToken: String,
        expiresAtMillis: Long? = null,
        loginUuid: String = "",
        beforeCommit: suspend () -> Unit = {},
    ): Result<Session> {
        val clean = accessToken.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
        if (clean.isEmpty()) return Result.failure(IllegalArgumentException("Access Token 不能为空"))
        val resolvedExpiry = expiresAtMillis
            ?: parseJwtExpiryMillis(clean)
            ?: (System.currentTimeMillis() + AppConfig.TOKEN_TTL_MS)
        if (resolvedExpiry <= System.currentTimeMillis()) {
            return Result.failure(IllegalArgumentException("该 123 Access Token 已过期"))
        }
        val cleanUuid = loginUuid.trim().ifBlank { UUID.randomUUID().toString().replace("-", "") }
        return try {
            beforeCommit()
            applyTokenWithExpiry(clean, cleanUuid, resolvedExpiry)
            Result.success(session)
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    /**
     * 登录响应统一解析：成功码兼容 0/200（原作者版只认 200，0 会被误判失败），
     * token/loginUuid 兼容大小写与 accessToken 等字段名，VerifyUser 兼容布尔/字符串/数字。
     */
    private suspend fun parseLoginOutcome(root: JsonObject, account: String): LoginOutcome {
        val code = root["code"]?.jsonPrimitive?.intOrNull ?: -1
        val data = root["data"] as? JsonObject
        val message = root["message"]?.jsonPrimitive?.contentOrNull
            ?: root["Message"]?.jsonPrimitive?.contentOrNull ?: ""
        val verifyUser = listOf("VerifyUser", "verifyUser").any { key ->
            val v = data?.get(key)?.jsonPrimitive
            v?.contentOrNull == "true" || v?.intOrNull == 1
        }
        if (code == 11000 || ((code == 0 || code == 200) && verifyUser) ||
            message.contains("安全验证")
        ) {
            return LoginOutcome.NeedVerify(account)
        }
        if (code != 0 && code != 200) {
            return LoginOutcome.Failure(message.ifEmpty { "登录失败（$code）" })
        }
        val token = listOf("token", "Token", "accessToken", "access_token")
            .firstNotNullOfOrNull { data?.get(it)?.jsonPrimitive?.contentOrNull?.takeIf { s -> s.isNotEmpty() } }
            .orEmpty()
        if (token.isEmpty()) return LoginOutcome.Failure("登录未返回凭证（$code）")
        val uuid = listOf("loginUuid", "LoginUuid", "uuid", "UUID")
            .firstNotNullOfOrNull { data?.get(it)?.jsonPrimitive?.contentOrNull?.takeIf { s -> s.isNotEmpty() } }
            ?: UUID.randomUUID().toString().replace("-", "")
        applyToken(token, uuid)
        return LoginOutcome.Ok
    }

    private suspend fun applyToken(token: String, loginUuid: String) =
        applyTokenWithExpiry(token, loginUuid, System.currentTimeMillis() + AppConfig.TOKEN_TTL_MS)

    private suspend fun applyTokenWithExpiry(token: String, loginUuid: String, expiresAt: Long) = sessionLock.withLock {
        val next = Session(token, expiresAt, loginUuid)
        withContext(Dispatchers.IO) { store.save(next) }
        session = next
        _state.value = AuthState.LoggedIn(next)
    }

    /**
     * 登录签名 URL。默认 Android 原生：签名 path 带 /api 前缀，与业务 profile 一致。
     * 备份网页口径：登录中心签名 path 不带 /api 前缀（与我们旧版 Net.signedQuery 一致）。
     */
    private fun signedLoginUrl(path: String, extraQuery: String = ""): String {
        val backup = AppConfig.USE_WEB_API_BACKUP
        val signed = ApiSigner.signed(
            now = System.currentTimeMillis(),
            random = (Math.random() * 10_000_000).toLong(),
            path = if (backup) path else "${AppConfig.API_PATH}$path",
            platform = if (backup) AppConfig.LOGIN_PLATFORM else AppConfig.PLATFORM,
            signVersion = if (backup) AppConfig.LOGIN_VERSION else AppConfig.SIGN_VERSION,
            fractionalTimestamp = true,
        )
        val query = listOf(extraQuery, "${signed.key}=${signed.value}")
            .filter { it.isNotEmpty() }.joinToString("&")
        val base = if (backup) AppConfig.LOGIN_BASE else AppConfig.API_BASE
        return "$base$path?$query"
    }

    private fun Request.Builder.loginHeaders(): Request.Builder = apply {
        if (AppConfig.USE_WEB_API_BACKUP) {
            // 网页口径备份头：登录中心 web/3。
            header("platform", AppConfig.LOGIN_PLATFORM)
            header("app-version", AppConfig.LOGIN_VERSION)
            header("origin", AppConfig.LOGIN_ORIGIN)
            header("referer", AppConfig.LOGIN_REFERER)
        } else {
            header("platform", AppConfig.PLATFORM)
            header("app-version", AppConfig.SIGN_VERSION)
            header("x-app-version", AppConfig.APP_VERSION)
            header("x-channel", AppConfig.CHANNEL)
            header("origin", AppConfig.ORIGIN)
            header("referer", AppConfig.REFERER)
        }
        header("accept", "application/json, text/plain, */*")
        header("accept-language", "zh-CN")
        DeviceIdentity.headers().forEach { (key, value) -> header(key, value) }
    }

    private suspend fun executeLogin(request: Request): JsonObject =
        CancellableHttp.use(Http.client.newCall(request)) { response, job ->
            val text = response.body?.byteStream()?.use { input -> BoundedInput.read(input, 4L * 1024 * 1024) { job.ensureActive() }.toString(Charsets.UTF_8) }.orEmpty()
            val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrElse {
                throw ApiException("登录失败（HTTP ${response.code}）", response.code)
            }
            if (response.code >= 400) {
                val message = root["message"]?.jsonPrimitive?.contentOrNull
                    ?: root["Message"]?.jsonPrimitive?.contentOrNull ?: ""
                throw ApiException(message.ifEmpty { "登录失败（HTTP ${response.code}）" }, response.code)
            }
            root
        }

    private suspend fun getLogin(path: String, query: String): JsonObject =
        executeLogin(Request.Builder().url(signedLoginUrl(path, query)).get().loginHeaders().build())

    private suspend fun postLogin(path: String, body: JsonObject): JsonObject =
        executeLogin(
            Request.Builder().url(signedLoginUrl(path))
                .post(body.toString().toRequestBody("application/json;charset=UTF-8".toMediaType()))
                .loginHeaders().build(),
        )
}
