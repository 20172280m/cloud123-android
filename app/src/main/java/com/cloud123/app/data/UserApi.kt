package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.remote.OpenApiClient
import com.cloud123.app.model.UserProfile
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 换绑手机号前置校验结果：allowed=false 时 reason 为服务端给出的原因。 */
data class ModifyPassportGate(
    val allowed: Boolean,
    val reason: String,
)

/** 实名信息：identified=true 时姓名/身份证由服务端持有，换绑页只读展示。 */
data class IdentifyProfile(
    val identified: Boolean,
    val certName: String,
    val certNo: String,
)

/** 账号接口：资料读取与个人信息页的账号安全写操作。 */
class UserApi(private val client: OpenApiClient) : CloudUserBackend {

    override suspend fun logout() { client.post("/user/logout", buildJsonObject {}) }

    override suspend fun profile(): UserProfile {
        val data = client.get("/user/info") ?: throw ApiException("用户信息未返回数据")
        return toProfile(data)
    }

    /** 修改昵称：POST /user/modify_info（安卓口径只发 nickname）。 */
    override suspend fun modifyNickname(nickname: String) {
        client.post("/user/modify_info", buildJsonObject { put("nickname", nickname) })
    }

    /** 修改头像：POST /user/upload_user_photo，multipart 字段名 head-pic。 */
    override suspend fun uploadAvatar(data: ByteArray, fileName: String, contentType: String) {
        client.postMultipart("/user/upload_user_photo", "head-pic", fileName, contentType, data)
    }

    /**
     * 重置密码发送短信验证码：operateType=8（ResetPwd）、operation=1、step=1。
     * 官方 Android H5 会先过网易易盾滑块，validate 即滑块回传的令牌；未取得令牌时由服务端返回风控提示。
     */
    override suspend fun sendPasswordCode(passport: String, validate: String) {
        val data = client.post(
            "/user/get_vcode",
            buildJsonObject {
                put("operateType", 8)
                put("operation", 1)
                put("passport", passport.toLongOrNull() ?: 0L)
                put("step", 1)
                put("validate", validate)
            },
        )
        if (data?.boolAny("VerifyUser") == true) {
            throw ApiException("请先完成安全验证")
        }
    }

    /** 重置密码：POST /user/forget_pwd（安卓 forgotPassword 口径）。 */
    override suspend fun resetPassword(passport: String, password: String, vcode: String) {
        client.post(
            "/user/forget_pwd",
            buildJsonObject {
                put("passport", passport.toLongOrNull() ?: 0L)
                put("password", password)
                put("password2", password)
                put("timestamp", System.currentTimeMillis())
                put("vcode", vcode)
            },
        )
    }

    /** 邮箱验证码（get/mail_code，安卓口径）：type 1=绑定、2=解绑。 */
    override suspend fun sendMailCode(mail: String, type: Int) {
        client.post(
            "/get/mail_code",
            buildJsonObject {
                put("type", type)
                put("mail", mail)
            },
        )
    }

    /** 绑定/解绑邮箱（option/mail，安卓口径）。 */
    override suspend fun updateEmail(mail: String, mailCode: String, type: Int) {
        client.post(
            "/option/mail",
            buildJsonObject {
                put("mail", mail)
                put("mail_code", mailCode)
                put("type", type)
            },
        )
    }

    /** 换绑手机号前置校验：GET /user/whether/modify_passport。 */
    override suspend fun modifyPassportGate(): ModifyPassportGate {
        val data = client.get("/user/whether/modify_passport")
        return ModifyPassportGate(
            allowed = data?.boolAny("status") == true,
            reason = data?.stringAny("text").orEmpty().trim(),
        )
    }

    /** 实名信息：GET /identify/info。 */
    override suspend fun identifyProfile(): IdentifyProfile {
        val data = client.get("/identify/info")
        return IdentifyProfile(
            identified = data?.intAny("identified") == 1,
            certName = data?.stringAny("certName").orEmpty().trim(),
            certNo = data?.stringAny("certNo").orEmpty().trim(),
        )
    }

    /** 换绑手机号：POST /v2/user/modify_passport；已实名时省略证件字段。 */
    override suspend fun changePassport(oldPassport: String, newPassport: String, certName: String, certNo: String) {
        client.post(
            "/v2/user/modify_passport",
            buildJsonObject {
                put("oldPassport", oldPassport)
                put("newPassport", newPassport)
                if (certName.isNotEmpty() && certNo.isNotEmpty()) {
                    put("certName", certName)
                    put("certNo", certNo)
                }
            },
        )
    }

    private fun toProfile(dto: JsonObject): UserProfile {
        val permanent = dto.longAny("SpacePermanentTotal", "SpacePermanent")
        val temp = dto.longAny("SpaceTemp")
        val used = dto.longAny("SpaceUsed", "UseSpace")
        val total = (permanent + temp).takeIf { it > 0 } ?: dto.longAny("SpaceUsedTotal")
        return UserProfile(
            uid = dto.longAny("UID", "UserID", "Uid"),
            nickname = dto.stringAny("Nickname", "NickName").ifEmpty { "123云盘用户" },
            avatarUrl = dto.stringAny("HeadImage", "HeadImg"),
            passport = dto.stringAny("Passport"),
            mail = dto.stringAny("Mail", "Email"),
            authentication = dto.boolAny("IsAuthentication"),
            isVip = dto.boolAny("Vip", "IsVip"),
            vipLevel = dto.intAny("VipLevel"),
            vipExpire = dto.stringAny("VipExpire"),
            spaceUsed = used,
            spaceTotal = total,
            fileCount = dto.longAny("FileCount"),
            safeBoxFileId = dto.longAny("SafeBoxFileId", "safeBoxFileId"),
            growthLevel = dto.intAny("GrowSpaceAddCount", "GrowthLevel"),
        )
    }
}
