package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.remote.OpenApiClient
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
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

data class ToolAuthorization(val appId: Long, val appName: String, val logo: String)

data class WebdavList(val accounts: List<WebdavAccount>, val serverAddress: String, val passport: String)

class MountCreatePending(cause: Throwable? = null) : Exception(
    "WebDAV 创建请求可能已受理；请刷新账号列表核对，未自动重复创建", cause,
)

class MountApi(private val client: OpenApiClient) {

    suspend fun list(): WebdavList {
        val data = client.get("/restful/goapi/v1/webdav/account/list") ?: throw ApiException("WebDAV 账号列表未返回数据")
        val accounts = (data["list"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.toAccount() }
        return WebdavList(accounts, data.stringAny("serverAddress"), data.stringAny("passport"))
    }

    suspend fun create(app: String, fileId: Long, permission: Int): WebdavAccount {
        val body = accountBody(null, app, fileId, permission)
        val data = try {
            client.post("/restful/goapi/v1/webdav/account/create", body)
                ?: throw MountCreatePending(ApiException("创建响应未返回账号信息"))
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (pending: MountCreatePending) {
            throw pending
        } catch (expired: com.cloud123.app.core.AuthExpiredException) {
            throw expired
        } catch (error: ApiException) {
            if (error.code == 0 || error.code == 408 || error.code in 500..599) throw MountCreatePending(error)
            throw error
        } catch (error: Exception) {
            throw MountCreatePending(error)
        }
        return try { data.toAccount() }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (error: Exception) { throw MountCreatePending(error) }
    }

    suspend fun update(id: Long, app: String, fileId: Long, permission: Int) {
        client.post("/restful/goapi/v1/webdav/account/update", accountBody(id, app, fileId, permission))
    }

    suspend fun tools(): List<ToolAuthorization> {
        val output = mutableListOf<ToolAuthorization>()
        val seen = mutableSetOf<Long>()
        for (page in 1..100) {
            val data = client.get("/restful/goapi/v1/oauth2/app_permission/list", mapOf("page" to page.toString(), "pageSize" to "100"))
                ?: throw ApiException("第三方授权列表未返回数据")
            val rows = data["oauthAppPermissionInfos"] as? JsonArray ?: throw ApiException("第三方授权列表格式无效")
            val batch = parseTools(data)
            require(batch.all { seen.add(it.appId) }) { "第三方授权分页重复，请刷新重试" }
            output += batch
            if (rows.size < 100) return output
        }
        throw ApiException("第三方授权数量超过支持上限")
    }

    suspend fun revoke(appId: Long) {
        require(appId > 0) { "授权应用 ID 无效" }
        client.delete("/restful/goapi/v1/oauth2/app_permission", mapOf("appId" to appId.toString()))
    }

    suspend fun delete(id: Long) {
        require(id > 0) { "WebDAV 账号 ID 无效" }
        client.get("/restful/goapi/v1/webdav/account/del", linkedMapOf("id" to id.toString()))
    }

    private fun JsonObject.toAccount(): WebdavAccount = parseAccount(this)

    companion object {
        internal fun accountBody(id: Long?, app: String, fileId: Long, permission: Int): JsonObject {
            require(app.trim().isNotEmpty() && app.trim().length <= 25) { "应用名称应为1至25个字符" }
            require(fileId >= 0 && permission in 1..2 && (id == null || id > 0)) { "WebDAV 授权参数无效" }
            return buildJsonObject {
                if (id != null) put("id", id)
                put("app", app.trim()); put("fileID", fileId); put("permission", permission)
            }
        }
        internal fun parseTools(data: JsonObject): List<ToolAuthorization> =
            (data["oauthAppPermissionInfos"] as? JsonArray ?: throw ApiException("第三方授权列表格式无效")).map { element ->
                val row = element as? JsonObject ?: throw ApiException("第三方授权条目格式无效")
                val id = row.longAny("appId")
                require(id > 0) { "第三方授权应用 ID 无效" }
                ToolAuthorization(id, row.stringAny("appName").ifBlank { "未命名应用" }, row.stringAny("logo"))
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
