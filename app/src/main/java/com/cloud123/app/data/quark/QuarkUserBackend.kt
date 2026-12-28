package com.cloud123.app.data.quark

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.core.QuarkConfig
import com.cloud123.app.data.CloudUserBackend
import com.cloud123.app.data.IdentifyProfile
import com.cloud123.app.data.ModifyPassportGate
import com.cloud123.app.data.remote.QuarkHttpClient
import com.cloud123.app.model.UserProfile
import kotlinx.coroutines.CancellationException

/** 夸克网盘账号资料后端（合并 `pan.quark.cn/account/info` 与 `/member` 容量/会员信息）。 */
class QuarkUserBackend(
    private val http: QuarkHttpClient,
) : CloudUserBackend {
    override suspend fun logout() {
        // Cookie 会话仅做本地清理，避免踢出用户的官方夸克 App 或网页端。
    }

    override suspend fun profile(): UserProfile {
        var accountFailure: Exception? = null
        val account = try {
            http.getJson(
                url = QuarkConfig.API_ACCOUNT_INFO,
                query = mapOf("fr" to "pc", "platform" to "pc"),
                includeClientParams = false,
                checkCode = false,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (expired: AuthExpiredException) {
            throw expired
        } catch (err: Exception) {
            accountFailure = err
            null
        }
        val member = http.getJson(
            url = QuarkConfig.API_MEMBER,
            query = mapOf(
                "fetch_subscribe" to "true",
                "fetch_identity" to "true",
                "_ch" to "home",
            ),
        )
        val cred = http.credentialProvider()
        val profile = QuarkMappers.toUserProfile(
            account = account,
            member = member,
            cookieUid = cred?.cookieValue("__uid").orEmpty(),
            fallbackUid = cred?.stableFallbackUid().orEmpty(),
        )
        if (profile.rawUid.isBlank()) {
            throw accountFailure ?: ApiException("未能获取夸克账号 UID，请重试或重新登录")
        }
        return profile
    }

    override suspend fun modifyNickname(nickname: String) =
        throw ApiException("请在夸克官方客户端或网页端修改昵称")

    override suspend fun uploadAvatar(data: ByteArray, fileName: String, contentType: String) =
        throw ApiException("请在夸克官方客户端或网页端修改头像")

    override suspend fun sendPasswordCode(passport: String, validate: String) =
        throw ApiException("夸克网盘不支持在此修改密码")

    override suspend fun resetPassword(passport: String, password: String, vcode: String) =
        throw ApiException("夸克网盘不支持在此修改密码")

    override suspend fun sendMailCode(mail: String, type: Int) =
        throw ApiException("夸克网盘不支持在此修改邮箱")

    override suspend fun updateEmail(mail: String, mailCode: String, type: Int) =
        throw ApiException("夸克网盘不支持在此修改邮箱")

    override suspend fun modifyPassportGate(): ModifyPassportGate =
        throw ApiException("夸克网盘不支持在此换绑手机")

    override suspend fun identifyProfile(): IdentifyProfile =
        throw ApiException("夸克网盘不支持在此查看实名信息")

    override suspend fun changePassport(oldPassport: String, newPassport: String, certName: String, certNo: String) =
        throw ApiException("夸克网盘不支持在此换绑手机")
}
