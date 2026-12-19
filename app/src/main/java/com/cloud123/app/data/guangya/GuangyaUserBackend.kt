package com.cloud123.app.data.guangya

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.CloudUserBackend
import com.cloud123.app.data.IdentifyProfile
import com.cloud123.app.data.ModifyPassportGate
import com.cloud123.app.data.remote.GuangyaAccountException
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.model.UserProfile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

class GuangyaUserBackend(private val http: GuangyaHttpClient) : CloudUserBackend {
    override suspend fun logout() = Unit

    override suspend fun profile(): UserProfile {
        val me = fetchUserMe()
        val assets = runCatching {
            http.apiPost("/assets/v1/get_assets", buildJsonObject {})
        }.getOrElse { cancelOrEmpty(it) }
        return GuangyaMappers.toUserProfile(me, assets)
    }

    private suspend fun fetchUserMe(): JsonObject {
        return try {
            http.accountRequest("/v1/user/me", method = "GET", authenticated = true)
        } catch (error: GuangyaAccountException) {
            if (error.httpStatus in setOf(404, 405, 501)) {
                http.accountRequest("/v1/user/me", method = "POST", authenticated = true)
            } else throw error
        }
    }

    private fun cancelOrEmpty(error: Throwable): JsonObject {
        if (error is kotlinx.coroutines.CancellationException) throw error
        return buildJsonObject {}
    }

    override suspend fun modifyNickname(nickname: String): Unit =
        throw ApiException("光鸭云盘网页协议暂不支持修改昵称")

    override suspend fun uploadAvatar(data: ByteArray, fileName: String, contentType: String): Unit =
        throw ApiException("光鸭云盘网页协议暂不支持修改头像")

    override suspend fun sendPasswordCode(passport: String, validate: String): Unit =
        throw ApiException("光鸭云盘请通过手机验证码登录管理账号")

    override suspend fun resetPassword(passport: String, password: String, vcode: String): Unit =
        throw ApiException("光鸭云盘暂不支持重置密码")

    override suspend fun sendMailCode(mail: String, type: Int): Unit =
        throw ApiException("光鸭云盘暂不支持绑定邮箱")

    override suspend fun updateEmail(mail: String, mailCode: String, type: Int): Unit =
        throw ApiException("光鸭云盘暂不支持绑定邮箱")

    override suspend fun modifyPassportGate(): ModifyPassportGate =
        ModifyPassportGate(allowed = false, reason = "光鸭云盘暂不支持在此更换手机号")

    override suspend fun identifyProfile(): IdentifyProfile =
        IdentifyProfile(identified = false, certName = "", certNo = "")

    override suspend fun changePassport(oldPassport: String, newPassport: String, certName: String, certNo: String): Unit =
        throw ApiException("光鸭云盘暂不支持在此更换手机号")
}
