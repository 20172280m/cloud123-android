package com.cloud123.app.auth

import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.BaiduConfig
import com.cloud123.app.core.BaiduCredential
import com.cloud123.app.core.Session
import com.cloud123.app.data.remote.BaiduHttpClient
import com.cloud123.app.data.remote.JsonDeep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.net.URI
import java.util.Locale
import java.util.UUID

data class BaiduQrInit(
    val sign: String,
    val imgUrl: String,
    val gid: String,
)

sealed interface BaiduQrPollOutcome {
    data object Waiting : BaiduQrPollOutcome
    data object Scanned : BaiduQrPollOutcome
    data class LoggedIn(val stored: BaiduStoredSession) : BaiduQrPollOutcome
    data class Expired(val message: String) : BaiduQrPollOutcome
    data class Canceled(val message: String) : BaiduQrPollOutcome
    data class Failure(val message: String) : BaiduQrPollOutcome
}

/**
 * 百度网盘认证仓库：
 * 1) 百度 App 扫码登录（getqrcode → channel/unicast 长轮询 → qrbdusslogin 拿 BDUSS → passport auth 补换 STOKEN）
 * 2) 手动粘贴 Cookie / BDUSS 导入登录（缺失 STOKEN 时自动补换，并用 uinfo + gettemplatevariable 核验）
 */
class BaiduAuthRepository(
    private val store: BaiduSessionPersistence,
    private val http: BaiduHttpClient,
) : AuthGateway {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val _state = MutableStateFlow<AuthState>(AuthState.Loading)
    override val state: StateFlow<AuthState> = _state.asStateFlow()

    private val lock = Mutex()
    @Volatile private var current: BaiduStoredSession = BaiduStoredSession()
    @Volatile private var storageWarning: String? = null

    init {
        http.credentialProvider = { current.credential.takeIf { it.isValid } }
        http.onSessionExpired = { failedCookie ->
            val token = currentTokenOrNull()
            if (token != null && failedCookie.isNotBlank() && token == failedCookie) {
                invalidate(token)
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
            storageWarning = "读取百度网盘登录状态失败，请重新登录"
            BaiduStoredSession()
        }
        lock.withLock {
            current = loaded
            http.clearCachedBdsToken()
            _state.value = if (loaded.hasLogin()) AuthState.LoggedIn(loaded.toSession()) else AuthState.LoggedOut
        }
    }

    fun currentCredentialOrNull(): BaiduCredential? = current.credential.takeIf { it.isValid }

    override fun currentTokenOrNull(): String? =
        current.takeIf { it.hasLogin() }?.credential?.toCookieHeader()

    override fun requireToken(): String =
        currentTokenOrNull() ?: throw AuthExpiredException("请先登录百度网盘")

    override fun loginUuid(): String = current.loginUuid

    override fun ensureCurrent(expectedToken: String) {
        val actual = currentTokenOrNull() ?: throw AuthExpiredException("请先登录百度网盘")
        if (actual != expectedToken) throw AuthExpiredException("百度网盘登录会话已变更")
    }

    override suspend fun invalidate(expectedToken: String) {
        lock.withLock {
            if (currentTokenOrNull() != expectedToken) return@withLock
            current = BaiduStoredSession()
            http.clearCachedBdsToken()
            store.clear()
            _state.value = AuthState.LoggedOut
        }
    }

    override suspend fun watchExpiry(expected: Session) {
        // Cookie 会话无固定本地过期时间，由服务端 errno=-6 实时触发。
    }

    override suspend fun logout() {
        lock.withLock {
            current = BaiduStoredSession()
            http.clearCachedBdsToken()
            store.clear()
            _state.value = AuthState.LoggedOut
        }
    }

    suspend fun startQrLogin(): Result<BaiduQrInit> = withContext(Dispatchers.IO) {
        runCatching {
            val gid = UUID.randomUUID().toString().uppercase(Locale.ROOT)
            val resp = http.getJson(
                url = BaiduConfig.API_QRCODE_GET,
                query = mapOf(
                    "lp" to "pc",
                    "qrloginfrom" to "pc",
                    "gid" to gid,
                    "apiver" to "v3",
                    "tpl" to "netdisk",
                    "tt" to System.currentTimeMillis().toString(),
                ),
                referer = "https://pan.baidu.com/",
                origin = "https://pan.baidu.com",
                authenticated = false,
                checkErrno = false,
            )
            parseQrInit(resp, gid)
        }
    }

    suspend fun pollQrLogin(init: BaiduQrInit): BaiduQrPollOutcome = withContext(Dispatchers.IO) {
        try {
            val now = System.currentTimeMillis().toString()
            val resp = http.getJson(
                url = BaiduConfig.API_QRCODE_POLL,
                query = mapOf(
                    "channel_id" to init.sign,
                    "tpl" to "netdisk",
                    "gid" to init.gid,
                    "apiver" to "v3",
                    "tt" to now,
                    "_" to now,
                ),
                referer = "https://pan.baidu.com/",
                origin = "https://pan.baidu.com",
                authenticated = false,
                checkErrno = false,
                longPoll = true,
            )
            val errno = (resp["errno"] as? JsonPrimitive)?.intOrNull ?: -1
            when (errno) {
                1 -> BaiduQrPollOutcome.Waiting
                2 -> BaiduQrPollOutcome.Expired("二维码已过期，请刷新")
                0 -> {
                    val channelVRaw = (resp["channel_v"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    val channelObj = runCatching { json.parseToJsonElement(channelVRaw) as? JsonObject }.getOrNull()
                        ?: return@withContext BaiduQrPollOutcome.Failure("扫码状态数据解析失败")
                    val status = (channelObj["status"] as? JsonPrimitive)?.intOrNull ?: -1
                    when (status) {
                        1 -> BaiduQrPollOutcome.Scanned
                        2 -> BaiduQrPollOutcome.Canceled("已在手机端取消登录")
                        0 -> {
                            val bdussTicket = (channelObj["v"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                            if (bdussTicket.isBlank()) {
                                return@withContext BaiduQrPollOutcome.Failure("扫码已确认但未返回登录票据，请重试")
                            }
                            val loginRes = http.getRawWithHeaders(
                                url = BaiduConfig.API_QRCODE_LOGIN,
                                query = mapOf(
                                    "v" to System.currentTimeMillis().toString(),
                                    "bduss" to bdussTicket,
                                    "u" to BaiduConfig.API_DISK_HOME,
                                    "loginVersion" to "v4",
                                    "qrcode" to "1",
                                    "tpl" to "netdisk",
                                    "apiver" to "v3",
                                    "tt" to System.currentTimeMillis().toString(),
                                ),
                                referer = "https://pan.baidu.com/",
                                origin = "https://pan.baidu.com",
                                authenticated = false,
                                followRedirects = false,
                            )
                            val cookies = BaiduHttpClient.parseCookiesFromSetCookieHeaders(loginRes.setCookies).toMutableMap()
                            val bduss = cookies["BDUSS"].orEmpty().ifBlank { bdussTicket }
                            val initial = BaiduCredential(
                                bduss = bduss,
                                stoken = cookies["STOKEN"].orEmpty(),
                                baiduid = cookies["BAIDUID"].orEmpty(),
                                ptoken = cookies["PTOKEN"].orEmpty(),
                            )
                            val enriched = enrichStokenIfNeeded(initial)
                            val uinfo = fetchUserInfo(enriched)
                                ?: return@withContext BaiduQrPollOutcome.Failure("扫码登录成功但获取网盘资料失败，请重试或改用 Cookie 导入")
                            val saved = commitCredential(enriched, uinfo)
                            BaiduQrPollOutcome.LoggedIn(saved)
                        }
                        else -> BaiduQrPollOutcome.Waiting
                    }
                }
                else -> BaiduQrPollOutcome.Failure("查询扫码状态失败（错误码 $errno）")
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: java.net.SocketTimeoutException) {
            BaiduQrPollOutcome.Waiting
        } catch (_: java.io.InterruptedIOException) {
            BaiduQrPollOutcome.Waiting
        } catch (error: Exception) {
            BaiduQrPollOutcome.Failure(error.message?.takeIf { it.isNotBlank() } ?: "查询扫码状态失败")
        }
    }

    suspend fun loginWithCookie(
        rawCookie: String,
        beforeCommit: suspend () -> Unit = {},
    ): LoginOutcome = withContext(Dispatchers.IO) {
        val parsed = BaiduCredential.fromCookieString(rawCookie)
            ?: return@withContext LoginOutcome.Failure("Cookie 格式无效，请包含 BDUSS（推荐同时包含 STOKEN）")
        try {
            val enriched = enrichStokenIfNeeded(parsed)
            val uinfo = fetchUserInfo(enriched)
                ?: return@withContext LoginOutcome.Failure("百度网盘 Cookie 已失效或无效，请重新获取")
            beforeCommit()
            commitCredential(enriched, uinfo)
            LoginOutcome.Ok
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            LoginOutcome.Failure(error.message?.takeIf { it.isNotBlank() } ?: "验证百度网盘 Cookie 失败")
        }
    }

    /** 仅携带 BDUSS 时，通过百度通行证跳转链自动补换 `pan.baidu.com` 域下的 STOKEN。 */
    private suspend fun enrichStokenIfNeeded(cred: BaiduCredential): BaiduCredential {
        if (cred.stoken.isNotBlank() || cred.bduss.isBlank()) return cred
        var currentUrl = "${BaiduConfig.API_PASSPORT_AUTH}?return_type=5&tpl=netdisk&u=${
            java.net.URLEncoder.encode(BaiduConfig.API_DISK_HOME, "UTF-8")
        }"
        val collected = linkedMapOf<String, String>()
        var working = cred
        repeat(6) {
            val res = try {
                http.getRawWithHeaders(
                    url = currentUrl,
                    referer = "https://pan.baidu.com/",
                    origin = "https://pan.baidu.com",
                    authenticated = false,
                    credentialOverride = working,
                    followRedirects = false,
                )
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                return working
            }
            val newCookies = BaiduHttpClient.parseCookiesFromSetCookieHeaders(res.setCookies)
            collected.putAll(newCookies)
            working = working.copy(
                bduss = collected["BDUSS"]?.takeIf { it.isNotBlank() } ?: working.bduss,
                stoken = collected["STOKEN"]?.takeIf { it.isNotBlank() } ?: working.stoken,
                baiduid = collected["BAIDUID"]?.takeIf { it.isNotBlank() } ?: working.baiduid,
                ptoken = collected["PTOKEN"]?.takeIf { it.isNotBlank() } ?: working.ptoken,
            )
            if (working.stoken.isNotBlank()) return working
            val nextLocation = res.location.trim()
            if (res.statusCode !in 300..399 || nextLocation.isEmpty()) return working
            val resolved = runCatching { URI(currentUrl).resolve(nextLocation) }.getOrNull() ?: return working
            val host = resolved.host?.lowercase(Locale.ROOT).orEmpty()
            val safeHost = host == "baidu.com" || host.endsWith(".baidu.com")
            if (!resolved.scheme.equals("https", ignoreCase = true) || !safeHost) return working
            currentUrl = resolved.toString()
        }
        return working
    }

    private suspend fun fetchUserInfo(cred: BaiduCredential): JsonObject? {
        val uinfo = try {
            http.getJson(
                url = BaiduConfig.API_USER_INFO,
                query = mapOf("method" to "uinfo"),
                authenticated = false,
                credentialOverride = cred,
                checkErrno = true,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        }
        if (uinfo != null) {
            val uk = JsonDeep.findString(uinfo, listOf("uk")).orEmpty()
            val name = JsonDeep.findString(uinfo, listOf("netdisk_name", "baidu_name")).orEmpty()
            if (uk.isNotBlank() || name.isNotBlank()) return uinfo
        }
        val tpl = try {
            http.getJson(
                url = BaiduConfig.API_TEMPLATE_VAR,
                query = mapOf(
                    "fields" to """["bdstoken","uk","username","photo"]""",
                    "web" to "1",
                    "app_id" to BaiduConfig.APP_ID,
                ),
                authenticated = false,
                credentialOverride = cred,
                checkErrno = true,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            null
        } ?: return null
        val result = tpl["result"] as? JsonObject ?: tpl
        val uk = JsonDeep.findString(result, listOf("uk")).orEmpty()
        return if (uk.isNotBlank()) result else null
    }

    private suspend fun commitCredential(
        credential: BaiduCredential,
        uinfo: JsonObject,
    ): BaiduStoredSession {
        val userId = JsonDeep.findString(uinfo, listOf("uk", "uid")).orEmpty()
            .ifBlank { credential.bduss.take(16) }
        val userName = JsonDeep.findString(uinfo, listOf("netdisk_name", "baidu_name", "username")).orEmpty()
        val stored = BaiduStoredSession(
            credential = credential,
            loginUuid = UUID.randomUUID().toString(),
            cachedUserId = userId,
            cachedName = userName,
        )
        lock.withLock {
            store.save(stored)
            current = stored
            http.clearCachedBdsToken()
            _state.value = AuthState.LoggedIn(stored.toSession())
        }
        return stored
    }

    internal companion object {
        internal fun parseQrInit(resp: JsonObject, gid: String): BaiduQrInit {
            val sign = JsonDeep.findString(resp, listOf("sign")).orEmpty()
            val rawImg = JsonDeep.findString(resp, listOf("imgurl")).orEmpty()
            val imgUrl = when {
                rawImg.startsWith("https://", ignoreCase = true) || rawImg.startsWith("http://", ignoreCase = true) -> rawImg
                rawImg.startsWith("//") -> "https:$rawImg"
                rawImg.isNotBlank() -> "https://$rawImg"
                else -> ""
            }
            require(sign.isNotBlank() && imgUrl.isNotBlank()) {
                "百度网盘未返回有效的二维码信息，请重试"
            }
            return BaiduQrInit(sign = sign, imgUrl = imgUrl, gid = gid)
        }
    }
}
