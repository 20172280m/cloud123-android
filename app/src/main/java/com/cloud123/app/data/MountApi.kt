package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.remote.OpenApiClient
import kotlinx.serialization.json.JsonArray
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

data class WebdavAccount(
    val id: Long,
    val app: String,
    val filePath: String,
    val password: String,
    val permission: Int,
    val createdAt: Long,
    /** null 表示服务端未给出目录 ID；编辑时必须重新选，不默认扩大到根目录。 */
    val folderId: Long? = null,
)

data class ToolAuthorization(
    val appId: String,
    val appName: String,
    val logo: String,
    /** Unique list key even when a malformed server row has no revocable ID. */
    val rowKey: String = "id:${appId.length}:$appId",
)

private val AUTHORIZATION_NUMERIC_ID = Regex("^[+-]?[0-9]+$")

internal fun requireAuthorizationRevokeId(appId: String): String {
    require(appId.isNotBlank()) { "授权应用 ID 无效" }
    return appId
}

private fun JsonObject.authorizationAppId(): String {
    val fields = listOf("appId", "appID", "app_id", "oauthAppId", "oauthAppID", "id", "clientId", "client_id")
    for (field in fields) {
        val primitive = this[field] as? JsonPrimitive ?: continue
        val raw = primitive.contentOrNull ?: continue
        val candidate = if (primitive.isString) raw.trim()
            else raw.takeIf(AUTHORIZATION_NUMERIC_ID::matches).orEmpty()
        if (candidate.isNotBlank()) return candidate
    }
    return ""
}

data class WebdavList(val accounts: List<WebdavAccount>, val serverAddress: String, val passport: String)

class MountCreatePending(cause: Throwable? = null) : Exception(
    "WebDAV 创建请求可能已受理；请刷新账号列表核对，未自动重复创建", cause,
)

internal fun mountCreatePendingKey(app: String, fileId: Long, permission: Int): String {
    val normalized = app.trim()
    require(normalized.isNotEmpty() && normalized.length <= 25 && fileId >= 0 && permission in 1..2) { "WebDAV 创建参数无效" }
    val bytes = "$normalized\u0000$fileId\u0000$permission".toByteArray(Charsets.UTF_8)
    return java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }
}

class MountApi(private val client: OpenApiClient) {
    private fun pendingPrefs() = com.cloud123.app.core.AccountStorage.preferences(
        com.cloud123.app.AppGraph.appContext, "cloud123_mount_create_pending",
    )

    private fun pendingKeys(): MutableSet<String> =
        pendingPrefs().getStringSet("keys", emptySet()).orEmpty().toMutableSet()

    private fun persistPending(keys: Set<String>) {
        val editor = pendingPrefs().edit()
        if (keys.isEmpty()) editor.remove("keys") else editor.putStringSet("keys", keys.toSet())
        check(editor.commit()) { "WebDAV 创建核对状态保存失败，未提交请求" }
    }

    fun clearPendingCreate(app: String, fileId: Long, permission: Int): Boolean {
        val key = mountCreatePendingKey(app, fileId, permission)
        val keys = pendingKeys()
        if (!keys.remove(key)) return false
        persistPending(keys)
        return true
    }

    suspend fun list(): WebdavList {
        val data = client.get("/restful/goapi/v1/webdav/account/list") ?: throw ApiException("WebDAV 账号列表未返回数据")
        val accounts = (data["list"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.toAccount() }
        return WebdavList(accounts, data.stringAny("serverAddress"), data.stringAny("passport"))
    }

    suspend fun create(app: String, fileId: Long, permission: Int): WebdavAccount = CREATE_LOCK.withLock {
        val body = accountBody(null, app, fileId, permission)
        val normalizedApp = app.trim()
        val key = mountCreatePendingKey(normalizedApp, fileId, permission)
        val pending = pendingKeys()
        if (key in pending) {
            val existing = try {
                list().accounts.firstOrNull {
                    it.app == normalizedApp && it.folderId == fileId && it.permission == permission
                }
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (error: Exception) {
                throw MountCreatePending(error)
            }
            if (existing != null) {
                persistPending(pending - key)
                return@withLock existing
            }
            throw MountCreatePending()
        }

        persistPending(pending + key) // Persist before the non-idempotent POST.
        val data = try {
            client.post("/restful/goapi/v1/webdav/account/create", body)
                ?: throw MountCreatePending(ApiException("创建响应未返回账号信息"))
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            // Cancellation can happen after the server has accepted the request. Keep the fence.
            throw cancel
        } catch (pendingError: MountCreatePending) {
            throw pendingError
        } catch (expired: com.cloud123.app.core.AuthExpiredException) {
            persistPending(pending - key)
            throw expired
        } catch (error: ApiException) {
            if (error.code == 0 || error.code == 408 || error.code in 500..599) throw MountCreatePending(error)
            persistPending(pending - key)
            throw error
        } catch (error: java.io.IOException) {
            if (com.cloud123.app.data.remote.BusinessRequestPolicy.isRequestNotSent(error)) {
                persistPending(pending - key)
                throw error
            }
            throw MountCreatePending(error)
        } catch (error: Exception) {
            throw MountCreatePending(error)
        }
        val created = try { data.toAccount() }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (error: Exception) { throw MountCreatePending(error) }
        persistPending(pending - key)
        created
    }

    suspend fun update(id: Long, app: String, fileId: Long, permission: Int) {
        client.post("/restful/goapi/v1/webdav/account/update", accountBody(id, app, fileId, permission))
    }

    suspend fun tools(): List<ToolAuthorization> {
        val output = mutableListOf<ToolAuthorization>()
        val seen = mutableSetOf<String>()
        for (page in 1..100) {
            val data = client.get("/restful/goapi/v1/oauth2/app_permission/list", mapOf("page" to page.toString(), "pageSize" to "100"))
                ?: throw ApiException("第三方授权列表未返回数据")
            val rows = data["oauthAppPermissionInfos"] as? JsonArray ?: throw ApiException("第三方授权列表格式无效")
            val batch = parseTools(data, page)
            require(batch.filter { it.appId.isNotBlank() }.all { seen.add(it.appId) }) { "第三方授权分页重复，请刷新重试" }
            output += batch
            if (rows.size < 100) return output
        }
        throw ApiException("第三方授权数量超过支持上限")
    }

    suspend fun revoke(appId: String) {
        client.delete(
            "/restful/goapi/v1/oauth2/app_permission",
            mapOf("appId" to requireAuthorizationRevokeId(appId)),
        )
    }

    suspend fun delete(id: Long) {
        require(id > 0) { "WebDAV 账号 ID 无效" }
        client.get("/restful/goapi/v1/webdav/account/del", linkedMapOf("id" to id.toString()))
    }

    private fun JsonObject.toAccount(): WebdavAccount = parseAccount(this)

    companion object {
        private val CREATE_LOCK = Mutex()
        internal fun accountBody(id: Long?, app: String, fileId: Long, permission: Int): JsonObject {
            require(app.trim().isNotEmpty() && app.trim().length <= 25) { "应用名称应为1至25个字符" }
            require(fileId >= 0 && permission in 1..2 && (id == null || id > 0)) { "WebDAV 授权参数无效" }
            return buildJsonObject {
                if (id != null) put("id", id)
                put("app", app.trim()); put("fileID", fileId); put("permission", permission)
            }
        }
        internal fun parseTools(data: JsonObject, page: Int = 1): List<ToolAuthorization> =
            (data["oauthAppPermissionInfos"] as? JsonArray ?: throw ApiException("第三方授权列表格式无效"))
                .mapIndexed { index, element ->
                    val row = element as? JsonObject ?: throw ApiException("第三方授权条目格式无效")
                    val id = row.authorizationAppId()
                    val appName = row.stringAny("appName", "app_name").ifBlank { "未命名应用" }
                    val logo = row.stringAny("logo", "appLogo", "app_logo")
                    val rowKey = if (id.isNotBlank()) "id:${id.length}:$id" else "missing:$page:$index"
                    ToolAuthorization(id, appName, logo, rowKey)
                }
        internal fun parseAccount(row: JsonObject): WebdavAccount {
            val rawPath = row["filePath"] as? JsonArray
            val paths = rawPath.orEmpty().mapNotNull { (it as? JsonObject)?.stringAny("name") }.filter { it.isNotBlank() }
            val last = rawPath?.lastOrNull() as? JsonObject
            val folder = when {
                rawPath == null -> null
                rawPath.isEmpty() -> 0L
                last == null || last["fileID"] == null && last["fileId"] == null -> null
                else -> last.longAny("fileID", "fileId").takeIf { it >= 0 }
            }
            val date = (row["date"] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
            val id = row.longAny("id")
            require(id > 0) { "WebDAV 账号 ID 无效" }
            return WebdavAccount(id, row.stringAny("app").ifBlank { "WebDAV" },
                paths.joinToString(" / ").ifBlank { "我的文件" }, row.stringAny("password"),
                row.intAny("permission").takeIf { it in 1..2 } ?: 2, parseDateTime(date), folder)
        }
    }
}
