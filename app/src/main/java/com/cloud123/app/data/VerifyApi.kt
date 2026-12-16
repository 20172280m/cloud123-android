package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.remote.OpenApiClient
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 安全验证域：网页端 11000「请安全验证」流程。
 * 阿里云验证码通过后 `get_vCodeV2` 发短信，`v_code/check` 校验；
 * 校验通过后调用方把 vCode 放回原请求重试。
 */
class VerifyApi(private val client: OpenApiClient) {

    suspend fun sendSmsCode(passport: String, captcha: String, operation: Int) {
        client.post(
            "/user/get_vCodeV2",
            buildJsonObject {
                put("operation", operation)
                put("passport", passport)
                put("platformAttr", "web")
                put("captcha", captcha)
                put("sceneId", VERIFY_SCENE_ID)
            },
        )
    }

    suspend fun checkSmsCode(passport: String, vCode: String, operation: Int) {
        client.get(
            "/v_code/check",
            mapOf(
                "operation" to operation.toString(),
                "passport" to passport,
                "vCode" to vCode,
                "verifyType" to "0",
            ),
        )
    }

    companion object {
        const val OPERATION_DEVICE_KICK = 6
        const val OPERATION_FILE_DELETE = 11
        const val OPERATION_LOGIN = 15
        const val VERIFY_SCENE_ID = "unts8f61"

        /** 11000/5002 都表示本轮操作需要先过短信安全验证。 */
        fun needsVerify(error: Throwable?): Boolean =
            error is ApiException && (error.code == 11000 || error.code == 5002)
    }
}
