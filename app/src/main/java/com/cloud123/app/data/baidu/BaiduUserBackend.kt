package com.cloud123.app.data.baidu

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.BaiduConfig
import com.cloud123.app.data.CloudUserBackend
import com.cloud123.app.data.IdentifyProfile
import com.cloud123.app.data.ModifyPassportGate
import com.cloud123.app.data.remote.BaiduHttpClient
import com.cloud123.app.model.UserProfile

/** 百度网盘账号资料后端（查询资料与容量，本地退出不注销其他设备）。 */
class BaiduUserBackend(
    private val http: BaiduHttpClient,
) : CloudUserBackend {
    override suspend fun logout() {
        // Cookie 会话仅做本地清理，避免踢出用户的官方百度网盘 App 或网页端。
    }

    override suspend fun profile(): UserProfile {
        val uinfo = http.getJson(
            url = BaiduConfig.API_USER_INFO,
            query = mapOf("method" to "uinfo"),
        )
        val quota = runCatching {
            http.getJson(
                url = BaiduConfig.API_QUOTA,
                query = mapOf("checkfree" to "1", "checkexpire" to "1"),
            )
        }.getOrNull()
        return BaiduMappers.toUserProfile(uinfo, quota)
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
