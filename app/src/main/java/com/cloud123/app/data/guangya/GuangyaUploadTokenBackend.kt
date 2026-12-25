package com.cloud123.app.data.guangya

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.remote.GuangyaHttpClient
import com.cloud123.app.data.remote.JsonDeep
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** 光鸭「TOKEN管理」中的写入授权 Token 条目。 */
data class GuangyaUploadToken(
    val tokenId: String,
    val uploadDirNamePath: String = "",
    val createdAtSec: Long = 0L,
)

/** 光鸭开放能力开发者凭证（VIP 可查看/创建）。 */
data class GuangyaDeveloperCreds(
    val clientId: String,
    val clientSecret: String,
)

/**
 * 光鸭云盘「TOKEN管理」后端，严格对齐官网 `https://www.guangyapan.com` 契约：
 * - `POST /developer/v1/upload_token/list` (`{page, page_size}`)
 * - `POST /developer/v1/upload_token/create` (`{}`)
 * - `POST /developer/v1/upload_token/delete` (`{token_id}`)
 * - `POST /developer/v1/developer/creds/list` (`{developer_uid}`)
 * - `POST /developer/v1/developer/creds/create` (`{name}`)
 */
class GuangyaUploadTokenBackend(private val http: GuangyaHttpClient) {
    suspend fun listTokens(page: Int = 1, pageSize: Int = 50): List<GuangyaUploadToken> {
        val resp = http.apiPost(
            path = PATH_LIST,
            body = buildJsonObject {
                put("page", page.coerceAtLeast(1))
                put("page_size", pageSize.coerceIn(1, 100))
            },
        )
        return parseTokenList(resp)
    }

    suspend fun createToken(): GuangyaUploadToken? {
        val resp = http.apiPost(path = PATH_CREATE, body = buildJsonObject {})
        return parseSingleToken(resp)
    }

    suspend fun deleteToken(tokenId: String) {
        val clean = tokenId.trim()
        require(clean.isNotEmpty()) { "TOKEN 不能为空" }
        http.apiPost(
            path = PATH_DELETE,
            body = buildJsonObject { put("token_id", clean) },
        )
    }

    suspend fun getOrCreateDeveloperCreds(developerUid: String): GuangyaDeveloperCreds {
        val uid = developerUid.trim()
        if (uid.isEmpty()) throw ApiException("用户信息获取失败，请稍后重试")
        val listResp = http.apiPost(
            path = PATH_CREDS_LIST,
            body = buildJsonObject { put("developer_uid", uid) },
        )
        parseDeveloperCreds(listResp)?.let { return it }
        val createResp = http.apiPost(
            path = PATH_CREDS_CREATE,
            body = buildJsonObject { put("name", "开发者凭证") },
        )
        return parseDeveloperCreds(createResp) ?: throw ApiException("未获取到开发者凭证")
    }

    companion object {
        const val PATH_LIST = "/developer/v1/upload_token/list"
        const val PATH_CREATE = "/developer/v1/upload_token/create"
        const val PATH_DELETE = "/developer/v1/upload_token/delete"
        const val PATH_CREDS_LIST = "/developer/v1/developer/creds/list"
        const val PATH_CREDS_CREATE = "/developer/v1/developer/creds/create"

        private val SHANGHAI_TZ: TimeZone = TimeZone.getTimeZone("Asia/Shanghai")

        fun parseTokenList(resp: JsonObject): List<GuangyaUploadToken> {
            val data = resp["data"] as? JsonObject
            val arr = (data?.get("list") as? JsonArray) ?: (resp["list"] as? JsonArray) ?: return emptyList()
            return arr.mapNotNull { (it as? JsonObject)?.let(::parseTokenObject) }
        }

        fun parseSingleToken(resp: JsonObject): GuangyaUploadToken? {
            val data = resp["data"] as? JsonObject ?: resp
            return parseTokenObject(data)
        }

        private fun parseTokenObject(obj: JsonObject): GuangyaUploadToken? {
            val tokenId = directString(obj, "token_id").orEmpty().trim()
            if (tokenId.isEmpty()) return null
            val dirPath = directString(obj, "upload_dir_name_path")
                ?: directString(obj, "dir_path")
                ?: directString(obj, "path")
                ?: ""
            val rawTime = directLong(obj, "ctime") ?: directLong(obj, "created_at") ?: 0L
            val sec = if (rawTime > 10_000_000_000L) rawTime / 1000L else rawTime
            return GuangyaUploadToken(
                tokenId = tokenId,
                uploadDirNamePath = dirPath.trim(),
                createdAtSec = sec.coerceAtLeast(0L),
            )
        }

        fun parseDeveloperCreds(resp: JsonObject): GuangyaDeveloperCreds? {
            val data = resp["data"] as? JsonObject ?: resp
            val target = (data["list"] as? JsonArray)?.firstOrNull() as? JsonObject ?: data
            val clientId = directString(target, "client_id") ?: JsonDeep.findString(target, listOf("client_id"))
            val clientSecret = directString(target, "client_secret") ?: JsonDeep.findString(target, listOf("client_secret"))
            if (clientId.isNullOrBlank() || clientSecret.isNullOrBlank()) return null
            return GuangyaDeveloperCreds(clientId = clientId.trim(), clientSecret = clientSecret.trim())
        }

        fun formatCreatedAt(epochSec: Long): String {
            if (epochSec <= 0L) return "—"
            val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).apply { timeZone = SHANGHAI_TZ }
            return fmt.format(Date(epochSec * 1000L))
        }

        private fun directString(obj: JsonObject, key: String): String? =
            (obj[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() }

        private fun directLong(obj: JsonObject, key: String): Long? {
            val p = obj[key] as? JsonPrimitive ?: return null
            return p.longOrNull ?: p.contentOrNull?.toLongOrNull()
        }
    }
}
