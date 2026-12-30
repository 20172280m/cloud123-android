package com.cloud123.app.data.baidu

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.BaiduConfig
import com.cloud123.app.data.CloudUserBackend
import com.cloud123.app.data.IdentifyProfile
import com.cloud123.app.data.ModifyPassportGate
import com.cloud123.app.data.remote.BaiduHttpClient
import com.cloud123.app.model.UserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/** 百度网盘账号资料后端（查询资料与容量，本地退出不注销其他设备）。 */
class BaiduUserBackend(
    private val http: BaiduHttpClient,
    private val webQuotaUrl: String = BaiduConfig.API_QUOTA,
    private val pcsQuotaUrl: String = BaiduConfig.API_PCS_QUOTA,
    private val bdsTokenProvider: suspend () -> String = { http.ensureBdsToken() },
) : CloudUserBackend {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    override suspend fun logout() {
        // Cookie 会话仅做本地清理，避免踢出用户的官方百度网盘 App 或网页端。
    }

    override suspend fun profile(): UserProfile {
        val uinfo = fetchUserInfo()
        val quota = fetchQuota()
        return BaiduMappers.toUserProfile(uinfo, quota)
    }

    private suspend fun fetchUserInfo(): JsonObject {
        val primary = try {
            http.getJson(
                url = BaiduConfig.API_USER_INFO,
                query = mapOf("method" to "uinfo"),
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            throw expired
        } catch (_: Exception) {
            null
        }
        if (primary != null) return primary
        val tpl = http.getJson(
            url = BaiduConfig.API_TEMPLATE_VAR,
            query = mapOf(
                "fields" to """["bdstoken","uk","username","photo"]""",
                "web" to "1",
                "app_id" to BaiduConfig.APP_ID,
                "clienttype" to "0",
            ),
        )
        return (tpl["result"] as? JsonObject) ?: tpl
    }

    internal suspend fun fetchQuota(): JsonObject? {
        // 1) 首选：PCS 容量接口（app_id=266719，仅需 BDUSS 即可直出完整 quota/used，不依赖网页 STOKEN）
        val pcsQuota = probeQuota(
            label = "pcs_266719",
            url = pcsQuotaUrl,
            query = mapOf(
                "method" to "info",
                "app_id" to PCS_QUOTA_APP_ID,
            ),
            referer = BaiduConfig.DLINK_REFERER,
            origin = "",
            userAgent = BaiduConfig.DOWNLOAD_USER_AGENT,
        )
        if (pcsQuota != null && BaiduMappers.extractQuotaTotal(pcsQuota) > 0L) {
            return pcsQuota
        }

        // 2) 回退：Web 标准容量接口（带 channel/web/app_id/clienttype/bdstoken，同源 GET 不附带跨域 Origin）
        val bdstoken = runCatching { bdsTokenProvider() }.getOrDefault("")
        val webQuery = buildWebQuotaQuery(bdstoken)
        val webQuota = probeQuota(
            label = "web",
            url = webQuotaUrl,
            query = webQuery,
            referer = BaiduConfig.REFERER,
            origin = "",
            userAgent = BaiduConfig.USER_AGENT,
        )
        if (webQuota != null && BaiduMappers.extractQuotaTotal(webQuota) > 0L) {
            return webQuota
        }

        // 3) 兜底：客户端 UA 查询 Web 容量接口
        val panUaQuota = probeQuota(
            label = "web_pan_ua",
            url = webQuotaUrl,
            query = mapOf("checkfree" to "1", "checkexpire" to "1"),
            referer = BaiduConfig.REFERER,
            origin = "",
            userAgent = BaiduConfig.PAN_USER_AGENT,
        )
        if (panUaQuota != null && BaiduMappers.extractQuotaTotal(panUaQuota) > 0L) {
            return panUaQuota
        }

        return pcsQuota ?: webQuota ?: panUaQuota
    }

    private suspend fun probeQuota(
        label: String,
        url: String,
        query: Map<String, String>,
        referer: String,
        origin: String,
        userAgent: String,
    ): JsonObject? {
        val raw = try {
            http.getRawWithHeaders(
                url = url,
                query = query,
                referer = referer,
                origin = origin,
                userAgent = userAgent,
                authenticated = true,
                followRedirects = true,
                allowNon2xx = true,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            throw expired
        } catch (err: Exception) {
            logWarn("quota[$label] request failed: ${err.javaClass.simpleName}: ${err.message}")
            return null
        }
        val trimmed = BaiduHttpClient.stripJsonp(raw.body)
        val obj = runCatching { json.parseToJsonElement(trimmed) as? JsonObject }.getOrNull()
        val errno = obj?.let {
            (it["errno"] as? JsonPrimitive)?.intOrNull
                ?: (it["error_code"] as? JsonPrimitive)?.intOrNull
        }
        if (raw.statusCode in 200..299 && obj != null && (errno == null || errno == 0)) {
            return obj
        }
        val errmsg = obj?.let {
            (it["errmsg"] as? JsonPrimitive)?.contentOrNull
                ?: (it["error_msg"] as? JsonPrimitive)?.contentOrNull
        }.orEmpty()
        logWarn("quota[$label] http=${raw.statusCode} errno=$errno errmsg=$errmsg")
        return null
    }

    private fun logWarn(msg: String) {
        try {
            android.util.Log.w(TAG, msg)
        } catch (_: Throwable) {
        }
    }

    internal companion object {
        private const val TAG = "BaiduUserBackend"
        private const val PCS_QUOTA_APP_ID = "266719"

        internal fun buildWebQuotaQuery(bdstoken: String): Map<String, String> = buildMap {
            put("checkfree", "1")
            put("checkexpire", "1")
            put("channel", "chunlei")
            put("web", "1")
            put("app_id", BaiduConfig.APP_ID)
            put("clienttype", "0")
            if (bdstoken.isNotBlank()) put("bdstoken", bdstoken)
        }
    }

    override suspend fun modifyNickname(nickname: String) =
        throw ApiException("请在百度网盘官方客户端或网页端修改昵称")

    override suspend fun uploadAvatar(data: ByteArray, fileName: String, contentType: String) =
        throw ApiException("请在百度网盘官方客户端或网页端修改头像")

    override suspend fun sendPasswordCode(passport: String, validate: String) =
        throw ApiException("百度网盘不支持在此修改密码")

    override suspend fun resetPassword(passport: String, password: String, vcode: String) =
        throw ApiException("百度网盘不支持在此修改密码")

    override suspend fun sendMailCode(mail: String, type: Int) =
        throw ApiException("百度网盘不支持在此修改邮箱")

    override suspend fun updateEmail(mail: String, mailCode: String, type: Int) =
        throw ApiException("百度网盘不支持在此修改邮箱")

    override suspend fun modifyPassportGate(): ModifyPassportGate =
        throw ApiException("百度网盘不支持在此换绑手机")

    override suspend fun identifyProfile(): IdentifyProfile =
        throw ApiException("百度网盘不支持在此查看实名信息")

    override suspend fun changePassport(oldPassport: String, newPassport: String, certName: String, certNo: String) =
        throw ApiException("百度网盘不支持在此换绑手机")
}
