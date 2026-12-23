package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.Pan115Config
import com.cloud123.app.data.CloudUserBackend
import com.cloud123.app.data.IdentifyProfile
import com.cloud123.app.data.ModifyPassportGate
import com.cloud123.app.data.remote.Pan115HttpClient
import com.cloud123.app.model.UserProfile

/** 115 网盘账号资料后端（仅查询资料与容量，本地退出不注销其他设备）。 */
class Pan115UserBackend(
    private val http: Pan115HttpClient,
) : CloudUserBackend {
    override suspend fun logout() {
        // Cookie 会话仅做本地清理，不远程注销以免踢掉用户的 115 官方客户端或网页端。
    }

    override suspend fun profile(): UserProfile {
        val nav = http.getJson(
            url = Pan115Config.API_USER_NAV,
            query = mapOf("_" to (System.currentTimeMillis() / 1000L).toString()),
        )
        val space = runCatching {
            http.getJson(url = Pan115Config.API_SPACE_INFO)
        }.getOrNull()
        return Pan115Mappers.toUserProfile(nav, space)
    }

    override suspend fun modifyNickname(nickname: String) =
        throw ApiException("请在 115 官方客户端或网页端修改昵称")

    override suspend fun uploadAvatar(data: ByteArray, fileName: String, contentType: String) =
        throw ApiException("请在 115 官方客户端或网页端修改头像")

    override suspend fun sendPasswordCode(passport: String, validate: String) =
        throw ApiException("115网盘不支持在此修改密码")

    override suspend fun resetPassword(passport: String, password: String, vcode: String) =
        throw ApiException("115网盘不支持在此修改密码")

    override suspend fun sendMailCode(mail: String, type: Int) =
        throw ApiException("115网盘不支持在此修改邮箱")

    override suspend fun updateEmail(mail: String, mailCode: String, type: Int) =
        throw ApiException("115网盘不支持在此修改邮箱")

    override suspend fun modifyPassportGate(): ModifyPassportGate =
        throw ApiException("115网盘不支持在此换绑手机")

    override suspend fun identifyProfile(): IdentifyProfile =
        throw ApiException("115网盘不支持在此查看实名信息")

    override suspend fun changePassport(oldPassport: String, newPassport: String, certName: String, certNo: String) =
        throw ApiException("115网盘不支持在此换绑手机")
}
