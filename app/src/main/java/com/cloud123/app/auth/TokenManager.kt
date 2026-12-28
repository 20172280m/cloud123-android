package com.cloud123.app.auth

import android.content.Context
import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.CloudProviderStore
import com.cloud123.app.data.CloudUserBackend
import com.cloud123.app.model.UserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.Base64
import java.util.Locale
import java.util.UUID

private val TOKEN_JSON = Json { ignoreUnknownKeys = true; isLenient = true }
private val PRETTY_TOKEN_JSON = Json { ignoreUnknownKeys = true; isLenient = true; prettyPrint = true }

/** 合理时间戳上限（2100-01-01），用于过滤 115 Cookie 哨兵值（如 Long.MAX_VALUE / 2）避免展示异常倒计时。 */
internal const val MAX_REASONABLE_TOKEN_EXPIRY_MILLIS = 4_102_444_800_000L

private fun looksLikePan115Cookie(raw: String): Boolean {
    val upper = raw.uppercase(Locale.ROOT)
    return upper.contains("UID=") && upper.contains("CID=") && upper.contains("SEID=")
}

private fun looksLikeBaiduCookie(raw: String): Boolean {
    val upper = raw.uppercase(Locale.ROOT)
    return upper.contains("BDUSS=")
}

private fun looksLikeQuarkCookie(raw: String): Boolean {
    val lower = raw.lowercase(Locale.ROOT)
    return lower.contains("__pus=") || lower.contains("__puus=")
}

/** 脱敏展示敏感令牌，防止完整凭证直接暴露在截屏或旁观者视野中。 */
fun maskToken(raw: String): String {
    val clean = raw.trim()
    if (clean.isEmpty()) return "未设置"
    if (clean.length <= 14) {
        return "${clean.take(3)}••••${clean.takeLast(3)}"
    }
    return "${clean.take(8)}••••••${clean.takeLast(6)}"
}

/** 从标准 JWT Payload 中解析 `exp` 字段并转为毫秒时间戳；非 JWT 或无 `exp` 返回 null。 */
fun parseJwtExpiryMillis(token: String): Long? {
    val clean = token.trim().removePrefix("Bearer ").removePrefix("bearer ").trim()
    val parts = clean.split('.')
    if (parts.size != 3 || parts[1].isBlank()) return null
    return runCatching {
        val payload = parts[1].replace('-', '+').replace('_', '/')
        val padded = payload + "=".repeat((4 - payload.length % 4) % 4)
        val decoded = String(Base64.getDecoder().decode(padded), Charsets.UTF_8)
        val obj = TOKEN_JSON.parseToJsonElement(decoded) as? JsonObject ?: return null
        val exp = obj["exp"]?.jsonPrimitive?.longOrNull ?: return null
        if (exp <= 0L) null else if (exp > 9_999_999_999L) exp else exp * 1000L
    }.getOrNull()
}

data class ParsedTokenPayload(
    val providerHint: CloudProvider? = null,
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresAtMillis: Long? = null,
    val deviceId: String = "",
    val userId: String = "",
    val phone: String = "",
    val label: String = "",
)

/**
 * 解析手动粘贴或导入的 Token 内容：
 * - 支持 `guangyapan` `token.json`、`guangya_flutter`、OpenList/LitePan 或本机导出 JSON；
 * - 也支持直接粘贴纯 `access_token` / JWT / `Bearer xxx` 字符串，自动解析 JWT 过期时间。
 */
fun parseTokenImportPayload(rawInput: String): ParsedTokenPayload {
    val clean = rawInput.trim().trimStart('\uFEFF')
    require(clean.isNotEmpty()) { "请输入或粘贴 Token 内容" }
    val root = runCatching { TOKEN_JSON.parseToJsonElement(clean) }.getOrNull()
    if (root is JsonObject) {
        val dataObj = (root["data"] as? JsonObject) ?: root
        fun str(vararg keys: String): String = keys.firstNotNullOfOrNull { k ->
            (dataObj[k] ?: root[k])?.let { el -> (el as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { null } }
        }.orEmpty()

        fun num(vararg keys: String): Long? = keys.firstNotNullOfOrNull { k ->
            (dataObj[k] ?: root[k])?.let { el ->
                val p = el as? kotlinx.serialization.json.JsonPrimitive ?: return@firstNotNullOfOrNull null
                p.longOrNull ?: p.contentOrNull?.trim()?.toLongOrNull()
            }
        }

        val providerRaw = str("provider", "driver_type", "driver", "cloudProvider").lowercase(Locale.ROOT)
        val rawAccess = str("access_token", "accessToken", "token", "cookie", "cookies")
            .removePrefix("Bearer ").removePrefix("bearer ")
            .removePrefix("Cookie:").removePrefix("cookie:").trim()
        val structuredPan115Cookie = if (rawAccess.isBlank()) {
            val uid = str("UID", "uid")
            val cid = str("CID", "cid")
            val seid = str("SEID", "seid")
            val kid = str("KID", "kid")
            if (uid.isNotBlank() && cid.isNotBlank() && seid.isNotBlank()) {
                buildString {
                    append("UID=$uid; CID=$cid; SEID=$seid")
                    if (kid.isNotBlank()) append("; KID=$kid")
                }
            } else {
                ""
            }
        } else {
            ""
        }
        val structuredBaiduCookie = if (rawAccess.isBlank() && structuredPan115Cookie.isBlank()) {
            val bduss = str("BDUSS", "bduss")
            val stoken = str("STOKEN", "stoken")
            val baiduid = str("BAIDUID", "baiduid")
            if (bduss.isNotBlank()) {
                buildString {
                    append("BDUSS=$bduss")
                    if (stoken.isNotBlank()) append("; STOKEN=$stoken")
                    if (baiduid.isNotBlank()) append("; BAIDUID=$baiduid")
                }
            } else {
                ""
            }
        } else {
            ""
        }
        val structuredQuarkCookie = if (rawAccess.isBlank() && structuredPan115Cookie.isBlank() && structuredBaiduCookie.isBlank()) {
            val pus = str("__pus", "pus")
            val puus = str("__puus", "puus")
            if (pus.isNotBlank() || puus.isNotBlank()) {
                buildString {
                    if (pus.isNotBlank()) append("__pus=$pus")
                    if (puus.isNotBlank()) {
                        if (isNotEmpty()) append("; ")
                        append("__puus=$puus")
                    }
                }
            } else {
                ""
            }
        } else {
            ""
        }
        val access = rawAccess.ifBlank { structuredPan115Cookie }.ifBlank { structuredBaiduCookie }.ifBlank { structuredQuarkCookie }
        val refresh = str("refresh_token", "refreshToken")
        require(access.isNotBlank() || refresh.isNotBlank()) {
            "JSON 中未找到 access_token / cookie / refresh_token"
        }
        val providerHint = when {
            providerRaw.contains("guangya") || providerRaw.contains("光鸭") -> CloudProvider.GUANGYA
            providerRaw.contains("pan115") || providerRaw.contains("115") -> CloudProvider.PAN115
            providerRaw.contains("baidu") || providerRaw.contains("百度") -> CloudProvider.BAIDU
            providerRaw.contains("quark") || providerRaw.contains("夸克") -> CloudProvider.QUARK
            providerRaw.contains("pikpak") -> CloudProvider.PIKPAK
            providerRaw.contains("123") -> CloudProvider.CLOUD123
            looksLikePan115Cookie(access) -> CloudProvider.PAN115
            looksLikeBaiduCookie(access) -> CloudProvider.BAIDU
            looksLikeQuarkCookie(access) -> CloudProvider.QUARK
            else -> null
        }
        val explicitExpiresAt = num("expires_at", "expiresAt", "expired_at", "expiredAt")?.let { ts ->
            val millis = when {
                ts <= 0L -> null
                ts > 9_999_999_999L -> ts
                else -> ts * 1000L
            }
            millis?.takeIf { it < MAX_REASONABLE_TOKEN_EXPIRY_MILLIS }
        } ?: num("expires_in", "expiresIn")?.takeIf { it > 0L }?.let { sec ->
            System.currentTimeMillis() + sec * 1000L
        } ?: parseJwtExpiryMillis(access)

        return ParsedTokenPayload(
            providerHint = providerHint,
            accessToken = access,
            refreshToken = refresh,
            expiresAtMillis = if (providerHint == CloudProvider.PAN115 || providerHint == CloudProvider.BAIDU || providerHint == CloudProvider.QUARK) null else explicitExpiresAt,
            deviceId = str("device_id", "deviceId", "deviceID"),
            userId = str("user_id", "userId", "uid", "sub"),
            phone = str("phone", "phone_number", "mobile", "account"),
            label = str("label", "remark", "name", "alias"),
        )
    }

    val stripped = clean
        .removePrefix("Bearer ").removePrefix("bearer ")
        .removePrefix("Cookie:").removePrefix("cookie:")
        .trim()
    if (looksLikePan115Cookie(stripped)) {
        val normalizedCookie = stripped.replace(Regex("\\s*[\\r\\n]+\\s*"), "; ").trim()
        return ParsedTokenPayload(
            providerHint = CloudProvider.PAN115,
            accessToken = normalizedCookie,
        )
    }
    if (looksLikeBaiduCookie(stripped)) {
        val normalizedCookie = stripped.replace(Regex("\\s*[\\r\\n]+\\s*"), "; ").trim()
        return ParsedTokenPayload(
            providerHint = CloudProvider.BAIDU,
            accessToken = normalizedCookie,
        )
    }
    if (looksLikeQuarkCookie(stripped)) {
        val normalizedCookie = stripped.replace(Regex("\\s*[\\r\\n]+\\s*"), "; ").trim()
        return ParsedTokenPayload(
            providerHint = CloudProvider.QUARK,
            accessToken = normalizedCookie,
        )
    }
    require(!stripped.contains('\n') && !stripped.contains('\r') && stripped.length >= 8) {
        "未识别到有效 Token / Cookie 或 JSON 对象"
    }
    return ParsedTokenPayload(
        accessToken = stripped,
        expiresAtMillis = parseJwtExpiryMillis(stripped),
    )
}

fun buildTokenExportJson(
    provider: CloudProvider,
    accessToken: String,
    refreshToken: String = "",
    expiresAtMillis: Long = 0L,
    deviceId: String = "",
    userId: String = "",
    phone: String = "",
    label: String = "",
    pretty: Boolean = true,
): String {
    val obj = buildJsonObject {
        put("provider", provider.id)
        if (label.isNotBlank()) put("label", label)
        val isCookieProvider = provider == CloudProvider.PAN115 || provider == CloudProvider.BAIDU || provider == CloudProvider.QUARK
        put("access_token", accessToken)
        if (isCookieProvider && accessToken.isNotBlank()) put("cookie", accessToken)
        if (refreshToken.isNotBlank()) put("refresh_token", refreshToken)
        if (!isCookieProvider && expiresAtMillis > 0L && expiresAtMillis < MAX_REASONABLE_TOKEN_EXPIRY_MILLIS) {
            put("expires_at", expiresAtMillis)
        }
        if (deviceId.isNotBlank()) put("device_id", deviceId)
        if (userId.isNotBlank()) put("user_id", userId)
        if (phone.isNotBlank()) put("phone", phone)
        put("exported_at", System.currentTimeMillis())
    }
    return if (pretty) PRETTY_TOKEN_JSON.encodeToString(JsonElement.serializer(), obj) else obj.toString()
}

@Serializable
data class TokenProfile(
    val id: String,
    val providerId: String,
    val label: String,
    val accessToken: String,
    val refreshToken: String = "",
    val expiresAtMillis: Long = 0L,
    val deviceId: String = "",
    val userId: String = "",
    val phone: String = "",
    val savedAtMillis: Long = System.currentTimeMillis(),
) {
    val provider: CloudProvider get() = CloudProvider.fromId(providerId)
}

interface TokenProfileBacking {
    fun readRaw(): String
    fun writeRaw(raw: String)
}

/** 已保存的多账号 Token 档案存储，按私有存储隔离。 */
class TokenProfileStore(private val backing: TokenProfileBacking) {
    constructor(context: Context) : this(
        object : TokenProfileBacking {
            private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            override fun readRaw(): String = prefs.getString(KEY_PROFILES, "").orEmpty()
            override fun writeRaw(raw: String) {
                check(prefs.edit().putString(KEY_PROFILES, raw).commit()) { "无法保存 Token 档案列表" }
            }
        },
    )

    private val lock = Any()
    private val _profiles = MutableStateFlow(readAllInternal())
    val profiles: StateFlow<List<TokenProfile>> = _profiles.asStateFlow()

    fun list(provider: CloudProvider? = null): List<TokenProfile> {
        val current = _profiles.value
        return if (provider == null) current else current.filter { it.provider == provider }
    }

    fun saveOrUpdate(profile: TokenProfile): TokenProfile {
        synchronized(lock) {
            val all = readAllInternal().toMutableList()
            val cleanAccess = profile.accessToken.trim()
            val cleanRefresh = profile.refreshToken.trim()
            val cleanLabel = profile.label.trim().ifBlank { "${profile.provider.shortLabel} 凭证" }
            val existingIndex = all.indexOfFirst {
                it.id == profile.id || (
                    it.provider == profile.provider && (
                        (cleanAccess.isNotBlank() && it.accessToken == cleanAccess) ||
                            (cleanRefresh.isNotBlank() && it.refreshToken == cleanRefresh)
                        )
                    )
            }
            val saved = profile.copy(
                id = if (existingIndex >= 0) all[existingIndex].id else profile.id.ifBlank { UUID.randomUUID().toString() },
                label = cleanLabel,
                accessToken = cleanAccess,
                refreshToken = cleanRefresh,
                savedAtMillis = System.currentTimeMillis(),
            )
            if (existingIndex >= 0) all.removeAt(existingIndex)
            all.add(0, saved)
            if (all.size > MAX_PROFILES) all.subList(MAX_PROFILES, all.size).clear()
            writeAllInternal(all)
            _profiles.value = all
            return saved
        }
    }

    fun rename(id: String, newLabel: String) {
        val clean = newLabel.trim()
        require(clean.isNotEmpty()) { "备注名称不能为空" }
        synchronized(lock) {
            val updated = readAllInternal().map { if (it.id == id) it.copy(label = clean) else it }
            writeAllInternal(updated)
            _profiles.value = updated
        }
    }

    fun delete(id: String) {
        synchronized(lock) {
            val updated = readAllInternal().filterNot { it.id == id }
            writeAllInternal(updated)
            _profiles.value = updated
        }
    }

    private fun readAllInternal(): List<TokenProfile> {
        val raw = backing.readRaw().trim()
        if (raw.isEmpty()) return emptyList()
        return runCatching { TOKEN_JSON.decodeFromString<List<TokenProfile>>(raw) }.getOrDefault(emptyList())
    }

    private fun writeAllInternal(items: List<TokenProfile>) {
        backing.writeRaw(TOKEN_JSON.encodeToString(items))
    }

    private companion object {
        const val PREFS_NAME = "cloud123_token_profiles"
        const val KEY_PROFILES = "profiles_json"
        const val MAX_PROFILES = 30
    }
}

data class ProviderTokenSnapshot(
    val provider: CloudProvider,
    val loggedIn: Boolean,
    val isActiveProvider: Boolean,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtMillis: Long,
    val loginUuid: String,
    val deviceId: String,
    val userId: String,
    val phone: String,
)

/** 双网盘 Token 查看、手动刷新、有效性校验、导入/切换统一协调器。 */
class TokenManager(
    private val providerStore: CloudProviderStore,
    private val cloud123Auth: AuthRepository,
    private val guangyaAuth: GuangyaAuthRepository,
    private val pan115Auth: Pan115AuthRepository,
    private val baiduAuth: BaiduAuthRepository,
    private val pikpakAuth: PikPakAuthRepository,
    private val quarkAuth: QuarkAuthRepository,
    private val cloud123Users: CloudUserBackend,
    private val guangyaUsers: CloudUserBackend,
    private val pan115Users: CloudUserBackend,
    private val baiduUsers: CloudUserBackend,
    private val pikpakUsers: CloudUserBackend,
    private val quarkUsers: CloudUserBackend,
    val profileStore: TokenProfileStore,
    private val onResetActiveSessionCache: suspend () -> Unit,
) {
    fun snapshot(provider: CloudProvider): ProviderTokenSnapshot = when (provider) {
        CloudProvider.CLOUD123 -> {
            val s = cloud123Auth.currentSessionSnapshot()
            val jwtExp = parseJwtExpiryMillis(s.token) ?: s.expiresAt
            ProviderTokenSnapshot(
                provider = provider,
                loggedIn = cloud123Auth.currentTokenOrNull() != null,
                isActiveProvider = providerStore.current == provider,
                accessToken = s.token,
                refreshToken = "",
                expiresAtMillis = jwtExp,
                loginUuid = s.loginUuid,
                deviceId = "",
                userId = "",
                phone = "",
            )
        }
        CloudProvider.GUANGYA -> {
            val c = guangyaAuth.currentCredentials()
            val jwtExp = parseJwtExpiryMillis(c.accessToken) ?: c.accessExpiresAt
            ProviderTokenSnapshot(
                provider = provider,
                loggedIn = c.hasLogin(),
                isActiveProvider = providerStore.current == provider,
                accessToken = c.accessToken,
                refreshToken = c.refreshToken,
                expiresAtMillis = jwtExp,
                loginUuid = c.loginUuid,
                deviceId = c.deviceId,
                userId = c.cachedUserId,
                phone = c.cachedPhone,
            )
        }
        CloudProvider.PAN115 -> {
            val cred = pan115Auth.currentCredentialOrNull()
            ProviderTokenSnapshot(
                provider = provider,
                loggedIn = cred?.isValid == true,
                isActiveProvider = providerStore.current == provider,
                accessToken = cred?.toCookieHeader().orEmpty(),
                refreshToken = "",
                expiresAtMillis = 0L,
                loginUuid = pan115Auth.loginUuid(),
                deviceId = "",
                userId = cred?.numericUserId.orEmpty(),
                phone = "",
            )
        }
        CloudProvider.BAIDU -> {
            val cred = baiduAuth.currentCredentialOrNull()
            ProviderTokenSnapshot(
                provider = provider,
                loggedIn = cred?.isValid == true,
                isActiveProvider = providerStore.current == provider,
                accessToken = cred?.toCookieHeader().orEmpty(),
                refreshToken = "",
                expiresAtMillis = 0L,
                loginUuid = baiduAuth.loginUuid(),
                deviceId = "",
                userId = "",
                phone = "",
            )
        }
        CloudProvider.PIKPAK -> {
            val s = pikpakAuth.currentSdkSessionOrNull()
            val jwtExp = s?.accessToken?.let { parseJwtExpiryMillis(it) }
                ?: s?.expiresAt?.takeIf { it > 0L }?.let { if (it > 9_999_999_999L) it else it * 1000L }
                ?: 0L
            ProviderTokenSnapshot(
                provider = provider,
                loggedIn = pikpakAuth.currentTokenOrNull() != null,
                isActiveProvider = providerStore.current == provider,
                accessToken = s?.accessToken.orEmpty(),
                refreshToken = s?.refreshToken.orEmpty(),
                expiresAtMillis = jwtExp,
                loginUuid = pikpakAuth.loginUuid(),
                deviceId = pikpakAuth.currentDeviceId(),
                userId = s?.sub.orEmpty(),
                phone = pikpakAuth.currentAccountLabel(),
            )
        }
        CloudProvider.QUARK -> {
            val cred = quarkAuth.currentCredentialOrNull()
            ProviderTokenSnapshot(
                provider = provider,
                loggedIn = cred?.isValid == true,
                isActiveProvider = providerStore.current == provider,
                accessToken = cred?.toCookieHeader().orEmpty(),
                refreshToken = "",
                expiresAtMillis = 0L,
                loginUuid = quarkAuth.loginUuid(),
                deviceId = "",
                userId = quarkAuth.cachedUserId(),
                phone = quarkAuth.cachedName(),
            )
        }
    }

    suspend fun verifyActiveToken(provider: CloudProvider): Result<UserProfile> {
        val snap = snapshot(provider)
        if (!snap.loggedIn) return Result.failure(IllegalStateException("${provider.displayName}当前未登录"))
        return try {
            val profile = when (provider) {
                CloudProvider.CLOUD123 -> cloud123Users.profile()
                CloudProvider.GUANGYA -> guangyaUsers.profile().also { p ->
                    guangyaAuth.updateCachedIdentity(userId = p.stableUid, phone = p.passport)
                }
                CloudProvider.PAN115 -> pan115Users.profile()
                CloudProvider.BAIDU -> baiduUsers.profile()
                CloudProvider.PIKPAK -> pikpakUsers.profile()
                CloudProvider.QUARK -> quarkUsers.profile()
            }
            Result.success(profile)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Result.failure(error)
        }
    }

    suspend fun refreshGuangyaToken(): Result<GuangyaCredentials> = guangyaAuth.refreshSessionNow()

    suspend fun refreshPikPakToken(): Result<io.github.nihildigit.pikpak.Session> = pikpakAuth.refreshSessionNow()

    suspend fun importToken(
        provider: CloudProvider,
        rawInput: String,
        saveAsProfile: Boolean = false,
        profileLabel: String = "",
    ): Result<ProviderTokenSnapshot> {
        val parsed = try {
            parseTokenImportPayload(rawInput)
        } catch (error: Exception) {
            return Result.failure(error)
        }
        return importParsedToken(
            provider = provider,
            accessToken = parsed.accessToken,
            refreshToken = parsed.refreshToken,
            expiresAtMillis = parsed.expiresAtMillis,
            deviceId = parsed.deviceId,
            userId = parsed.userId,
            phone = parsed.phone,
            saveAsProfile = saveAsProfile,
            profileLabel = profileLabel.ifBlank { parsed.label },
        )
    }

    suspend fun importParsedToken(
        provider: CloudProvider,
        accessToken: String,
        refreshToken: String = "",
        expiresAtMillis: Long? = null,
        deviceId: String = "",
        userId: String = "",
        phone: String = "",
        saveAsProfile: Boolean = false,
        profileLabel: String = "",
    ): Result<ProviderTokenSnapshot> {
        val wasActive = providerStore.current == provider
        val previousToken = snapshot(provider).accessToken
        val beforeCommit: suspend () -> Unit = {
            if (wasActive && previousToken.isNotBlank() && previousToken != accessToken.trim()) {
                onResetActiveSessionCache()
            }
        }
        val applyingResult: Result<Unit> = when (provider) {
            CloudProvider.CLOUD123 -> {
                cloud123Auth.importToken(
                    accessToken = accessToken,
                    expiresAtMillis = expiresAtMillis,
                    beforeCommit = beforeCommit,
                ).map { Unit }
            }
            CloudProvider.GUANGYA -> {
                guangyaAuth.importTokenCredentials(
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    expiresAtMillis = expiresAtMillis,
                    deviceId = deviceId,
                    userId = userId,
                    phone = phone,
                    beforeCommit = beforeCommit,
                ).map { Unit }
            }
            CloudProvider.PAN115 -> {
                when (val outcome = pan115Auth.loginWithCookie(accessToken)) {
                    is LoginOutcome.Ok -> {
                        val nextCookie = snapshot(CloudProvider.PAN115).accessToken
                        if (wasActive && previousToken.isNotBlank() && previousToken != nextCookie) {
                            onResetActiveSessionCache()
                        }
                        Result.success(Unit)
                    }
                    is LoginOutcome.Failure -> Result.failure(IllegalStateException(outcome.message))
                    is LoginOutcome.NeedVerify -> Result.failure(IllegalStateException("请使用 115 扫码登录完成验证"))
                }
            }
            CloudProvider.BAIDU -> {
                when (val outcome = baiduAuth.loginWithCookie(accessToken, beforeCommit = beforeCommit)) {
                    is LoginOutcome.Ok -> Result.success(Unit)
                    is LoginOutcome.Failure -> Result.failure(IllegalStateException(outcome.message))
                    is LoginOutcome.NeedVerify -> Result.failure(IllegalStateException("请使用百度网盘扫码登录完成验证"))
                }
            }
            CloudProvider.PIKPAK -> {
                pikpakAuth.importTokenCredentials(
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    expiresAtMillis = expiresAtMillis,
                    deviceId = deviceId,
                    userId = userId,
                    label = profileLabel.ifBlank { phone },
                    beforeCommit = beforeCommit,
                ).map { Unit }
            }
            CloudProvider.QUARK -> {
                runCatching {
                    quarkAuth.loginWithCookie(accessToken, beforeCommit = beforeCommit)
                }.map { Unit }
            }
        }
        if (applyingResult.isFailure) {
            return Result.failure(applyingResult.exceptionOrNull() ?: IllegalStateException("导入 Token 失败"))
        }
        val currentSnap = snapshot(provider)
        if (saveAsProfile) {
            val defaultLabel = profileLabel.ifBlank {
                currentSnap.phone.ifBlank { currentSnap.userId.ifBlank { "${provider.shortLabel} ${maskToken(currentSnap.accessToken)}" } }
            }
            profileStore.saveOrUpdate(
                TokenProfile(
                    id = UUID.randomUUID().toString(),
                    providerId = provider.id,
                    label = defaultLabel,
                    accessToken = currentSnap.accessToken,
                    refreshToken = currentSnap.refreshToken,
                    expiresAtMillis = currentSnap.expiresAtMillis,
                    deviceId = currentSnap.deviceId,
                    userId = currentSnap.userId,
                    phone = currentSnap.phone,
                ),
            )
        }
        return Result.success(currentSnap)
    }

    fun saveCurrentAsProfile(provider: CloudProvider, customLabel: String): Result<TokenProfile> {
        val snap = snapshot(provider)
        if (!snap.loggedIn && snap.accessToken.isBlank() && snap.refreshToken.isBlank()) {
            return Result.failure(IllegalStateException("${provider.displayName}当前没有可保存的登录凭证"))
        }
        val label = customLabel.trim().ifBlank {
            snap.phone.ifBlank { snap.userId.ifBlank { "${provider.shortLabel} (${maskToken(snap.accessToken)})" } }
        }
        val saved = profileStore.saveOrUpdate(
            TokenProfile(
                id = UUID.randomUUID().toString(),
                providerId = provider.id,
                label = label,
                accessToken = snap.accessToken,
                refreshToken = snap.refreshToken,
                expiresAtMillis = snap.expiresAtMillis,
                deviceId = snap.deviceId,
                userId = snap.userId,
                phone = snap.phone,
            ),
        )
        return Result.success(saved)
    }

    suspend fun activateProfile(profile: TokenProfile): Result<ProviderTokenSnapshot> =
        importParsedToken(
            provider = profile.provider,
            accessToken = profile.accessToken,
            refreshToken = profile.refreshToken,
            expiresAtMillis = profile.expiresAtMillis.takeIf { it > 0L },
            deviceId = profile.deviceId,
            userId = profile.userId,
            phone = profile.phone,
            profileLabel = profile.label,
            saveAsProfile = false,
        )
}
