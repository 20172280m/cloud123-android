package com.cloud123.app.data.pikpak

import com.cloud123.app.auth.PikPakAuthRepository
import com.cloud123.app.core.ApiException
import com.cloud123.app.data.CloudUserBackend
import com.cloud123.app.data.IdentifyProfile
import com.cloud123.app.data.ModifyPassportGate
import com.cloud123.app.model.UserProfile
import io.github.nihildigit.pikpak.getQuota
import io.github.nihildigit.pikpak.getUserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** PikPak 账号资料与容量后端（复用 pikpak-kotlin 的 getUserProfile + getQuota）。 */
class PikPakUserBackend(
    private val auth: PikPakAuthRepository,
) : CloudUserBackend {
    override suspend fun logout() {
        // 仅清理本地会话，不触发服务端注销。
    }

    override suspend fun profile(): UserProfile = try {
        val cli = auth.client()
        coroutineScope {
            val userDef = async { cli.getUserProfile() }
            val quotaDef = async { runCatching { cli.getQuota() }.getOrNull() }
            PikPakMappers.toUserProfile(
                profile = userDef.await(),
                quota = quotaDef.await(),
                fallbackLabel = auth.currentAccountLabel(),
            )
        }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Throwable) {
        PikPakMappers.rethrowAsAppError(error)
    }

    override suspend fun modifyNickname(nickname: String) =
        throw ApiException("请在 PikPak 官方客户端或网页端修改昵称")

    override suspend fun uploadAvatar(data: ByteArray, fileName: String, contentType: String) =
        throw ApiException("请在 PikPak 官方客户端或网页端修改头像")

    override suspend fun sendPasswordCode(passport: String, validate: String) =
        throw ApiException("PikPak 不支持在此修改密码")

    override suspend fun resetPassword(passport: String, password: String, vcode: String) =
        throw ApiException("PikPak 不支持在此修改密码")

    override suspend fun sendMailCode(mail: String, type: Int) =
        throw ApiException("PikPak 不支持在此修改邮箱")

    override suspend fun updateEmail(mail: String, mailCode: String, type: Int) =
        throw ApiException("PikPak 不支持在此修改邮箱")

    override suspend fun modifyPassportGate(): ModifyPassportGate =
        throw ApiException("PikPak 不支持在此换绑手机")

    override suspend fun identifyProfile(): IdentifyProfile =
        throw ApiException("PikPak 不支持在此查看实名信息")

    override suspend fun changePassport(oldPassport: String, newPassport: String, certName: String, certNo: String) =
        throw ApiException("PikPak 不支持在此换绑手机")
}
