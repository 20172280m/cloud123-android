package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.Pan115Config
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.data.remote.Pan115HttpClient
import com.cloud123.app.model.PanFile
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray

/**
 * 115「老乡」（网页端 `https://115.com/chat`）原生数据后端。
 * 复用现有 115 Cookie（`UID`/`CID`/`SEID`/`KID`）访问 `pmsg.115.com`、`msg.115.com`、`home.115.com`。
 */
class Pan115ChatBackend(
    private val http: Pan115HttpClient,
    private val userIdProvider: () -> String,
) {
    fun currentUserId(): String = userIdProvider().trim()

    suspend fun listConversations(skip: Int = 0, limit: Int = 50): List<Pan115Conversation> {
        val resp = http.getJson(
            url = Pan115Config.API_CHAT_CONTACTS,
            referer = Pan115Config.CHAT_REFERER,
            query = mapOf(
                "limit" to limit.coerceIn(1, 100).toString(),
                "skip" to skip.coerceAtLeast(0).toString(),
                "t" to "1",
                "r" to "",
                "compact_notice" to "1",
                "hide_sys_notice" to "1",
            ),
        )
        val rows = extractList(resp)
        return rows.mapNotNull(Pan115ChatParsers::parseConversation)
            .sortedWith(compareByDescending<Pan115Conversation> { it.isPinned }.thenByDescending { it.lastMessageTimeMs })
    }

    suspend fun listFriends(page: Int = 0, limit: Int = 100): List<Pan115Friend> {
        val resp = http.getJson(
            url = Pan115Config.API_CHAT_FRIENDS,
            referer = Pan115Config.CHAT_REFERER,
            query = mapOf(
                "page" to page.coerceAtLeast(0).toString(),
                "limit" to limit.coerceIn(1, 200).toString(),
                "status" to "1",
            ),
        )
        return extractList(resp).mapNotNull(Pan115ChatParsers::parseFriend)
    }

    suspend fun listGroups(skip: Int = 0, limit: Int = 50): List<Pan115Group> {
        val resp = http.getJson(
            url = Pan115Config.API_CHAT_GROUP_LIST,
            referer = Pan115Config.CHAT_REFERER,
            query = mapOf(
                "skip" to skip.coerceAtLeast(0).toString(),
                "limit" to limit.coerceIn(1, 100).toString(),
            ),
        )
        return extractList(resp).mapNotNull(Pan115ChatParsers::parseGroup)
    }

    suspend fun searchUsers(keyword: String): List<Pan115Friend> {
        val kw = keyword.trim()
        if (kw.isEmpty()) return emptyList()
        val resp = http.getJson(
            url = Pan115Config.API_CHAT_FRIEND_SEARCH,
            referer = Pan115Config.CHAT_REFERER,
            query = mapOf("keyword" to kw),
        )
        return extractList(resp).mapNotNull(Pan115ChatParsers::parseFriend)
    }

    suspend fun listFriendRequests(page: Int = 0, limit: Int = 30): List<Pan115FriendRequest> {
        val resp = http.getJson(
            url = Pan115Config.API_CHAT_FRIEND_CHECK_LIST,
            referer = Pan115Config.CHAT_REFERER,
            query = mapOf(
                "page" to page.coerceAtLeast(0).toString(),
                "limit" to limit.coerceIn(1, 100).toString(),
                "yun" to "0",
            ),
        )
        return extractList(resp).mapNotNull(Pan115ChatParsers::parseFriendRequest)
    }

    suspend fun sendFriendRequest(fid: String, context: String = "", noteName: String = "") {
        val cleanFid = fid.trim()
        require(cleanFid.isNotEmpty()) { "用户 ID 不能为空" }
        val form = mutableListOf("fid" to cleanFid)
        if (context.isNotBlank()) form += "context" to context.trim()
        if (noteName.isNotBlank()) form += "note_name" to noteName.trim()
        http.postForm(
            url = Pan115Config.API_CHAT_FRIEND_ADD_REQ,
            referer = Pan115Config.CHAT_REFERER,
            form = form,
        )
    }

    suspend fun acceptFriendRequest(fid: String) {
        val cleanFid = fid.trim()
        require(cleanFid.isNotEmpty()) { "用户 ID 不能为空" }
        http.postForm(
            url = Pan115Config.API_CHAT_FRIEND_ACCEPT,
            referer = Pan115Config.CHAT_REFERER,
            form = listOf("fid" to cleanFid, "ignore" to "0"),
        )
    }

    /** 拉取聊天历史（按时间从旧到新排列，方便底部最新展示）。 */
    suspend fun getHistory(
        contactId: String,
        startMid: String = "0",
        endMid: String = "0",
        limit: Int = 25,
    ): Pair<List<Pan115ChatMessage>, Boolean> {
        val cleanStart = startMid.filter(Char::isDigit).ifEmpty { "0" }
        val cleanEnd = endMid.filter(Char::isDigit).ifEmpty { "0" }
        val contactsJson = """{"$contactId":[$cleanStart,$cleanEnd]}"""
        val resp = http.getJson(
            url = Pan115Config.API_CHAT_HISTORY,
            referer = Pan115Config.CHAT_REFERER,
            query = mapOf(
                "contacts" to contactsJson,
                "limit" to limit.coerceIn(1, 100).toString(),
                "order" to "0",
                "include" to "1",
            ),
        )
        val data = resp["data"] as? JsonObject ?: return emptyList<Pan115ChatMessage>() to false
        val bucket = data[contactId] as? JsonObject ?: return emptyList<Pan115ChatMessage>() to false
        val rows = (bucket["list"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val me = currentUserId()
        val messages = rows.mapNotNull { Pan115ChatParsers.parseMessage(it, contactId, me) }
            .sortedWith(compareBy<Pan115ChatMessage> { it.sendTimeMs }.thenBy { it.mid.toLongOrNull() ?: 0L })
        val leftFlag = Pan115Mappers.directInt(bucket, "left") ?: 0
        val hasMore = leftFlag > 0 || (bucket["left"]?.toString()?.trim('"') == "true")
        return messages to hasMore
    }

    suspend fun searchHistory(contactId: String, keyword: String, limit: Int = 30): List<Pan115ChatMessage> {
        val kw = keyword.trim()
        if (kw.isEmpty()) return emptyList()
        val query = mutableMapOf(
            "contact_id" to contactId,
            "keyword" to kw,
            "limit" to limit.coerceIn(1, 100).toString(),
        )
        val resp = http.getJson(
            url = Pan115Config.API_CHAT_SEARCH,
            referer = Pan115Config.CHAT_REFERER,
            query = query,
        )
        val me = currentUserId()
        return extractList(resp).mapNotNull { Pan115ChatParsers.parseMessage(it, contactId, me) }
    }

    suspend fun sendText(contactId: String, text: String): String {
        val clean = text.trim()
        require(clean.isNotEmpty()) { "消息内容不能为空" }
        val payload = buildJsonObject { put("b", clean) }.toString()
        val resp = http.postForm(
            url = Pan115Config.API_CHAT_SEND,
            referer = Pan115Config.CHAT_REFERER,
            form = listOf(
                "contact_id" to contactId,
                "from" to "0",
                "message" to payload,
                "session_id" to System.currentTimeMillis().toString(),
            ),
        )
        val data = resp["data"] as? JsonObject
        return data?.let { Pan115Mappers.directString(it, "mid") } ?: Pan115Mappers.directString(resp, "mid").orEmpty()
    }

    /** 发送 115 网盘文件（使用 `pmsg.115.com` 普通会话字段 `pickcode` / `pid`）。 */
    suspend fun sendFiles(contactId: String, files: List<PanFile>): String {
        require(files.isNotEmpty()) { "请至少选择一个文件" }
        val missingPickCode = files.firstOrNull { it.s3KeyFlag.isBlank() }
        if (missingPickCode != null) {
            throw ApiException("文件「${missingPickCode.name}」缺少 115 pickCode，无法发送")
        }
        val payload = buildJsonObject {
            putJsonArray("file") {
                files.forEach { file ->
                    addJsonObject {
                        put("pickcode", file.s3KeyFlag)
                        put("pid", Pan115Mappers.normalizeParentId(file.parentId))
                        put("t", (file.modifiedAt / 1000L).coerceAtLeast(0L).toString())
                        put("n", file.name)
                        put("s", if (file.isFolder) 0L else file.size.coerceAtLeast(0L))
                        put("folder", if (file.isFolder) 1 else 0)
                        put("sha1", file.etag)
                        put("video", if (!file.isFolder && fileCategoryOf(file.name) == FileCategory.VIDEO) 1 else 0)
                    }
                }
            }
        }.toString()
        val resp = http.postForm(
            url = Pan115Config.API_CHAT_SEND,
            referer = Pan115Config.CHAT_REFERER,
            form = listOf(
                "contact_id" to contactId,
                "from" to "0",
                "message" to payload,
                "session_id" to System.currentTimeMillis().toString(),
            ),
        )
        val data = resp["data"] as? JsonObject
        return data?.let { Pan115Mappers.directString(it, "mid") } ?: Pan115Mappers.directString(resp, "mid").orEmpty()
    }

    suspend fun receiveFiles(
        contactId: String,
        mid: String,
        snapIds: List<String>,
        targetFolderId: String = "0",
    ) {
        val cleanIds = snapIds.filter { it.isNotBlank() }
        require(cleanIds.isNotEmpty()) { "缺少文件快照 ID，无法转存" }
        val form = mutableListOf(
            "contact_id" to contactId,
            "mid" to mid,
            "snap_ids" to cleanIds.joinToString(","),
            "target" to Pan115Mappers.normalizeParentId(targetFolderId),
        )
        http.postForm(
            url = Pan115Config.API_CHAT_RECEIVE_FILES,
            referer = Pan115Config.CHAT_REFERER,
            form = form,
        )
    }

    suspend fun markRead(contactId: String, mid: String = "") {
        runCatching {
            http.postForm(
                url = Pan115Config.API_CHAT_SET_READ,
                referer = Pan115Config.CHAT_REFERER,
                form = listOf(
                    "contact_id" to contactId,
                    "session_id" to System.currentTimeMillis().toString(),
                    "mid" to mid,
                ),
            )
        }
    }

    suspend fun recallMessage(contactId: String, mid: String) {
        http.postForm(
            url = Pan115Config.API_CHAT_RECALL,
            referer = Pan115Config.CHAT_REFERER,
            form = listOf("contact_id" to contactId, "mid" to mid),
        )
    }

    suspend fun deleteMessages(contactId: String, mids: List<String>) {
        if (mids.isEmpty()) return
        http.postForm(
            url = Pan115Config.API_CHAT_DELETE_HISTORY,
            referer = Pan115Config.CHAT_REFERER,
            form = listOf("contact_id" to contactId, "mids" to mids.joinToString(",")),
        )
    }

    suspend fun listNoticeChannels(): List<Pan115NoticeChannel> {
        val resp = http.getJson(
            url = Pan115Config.API_CHAT_NOTICE_CHANNELS,
            referer = Pan115Config.CHAT_REFERER,
        )
        return extractList(resp).mapNotNull(Pan115ChatParsers::parseNoticeChannel)
    }

    suspend fun listSystemNotices(start: Int = 0, limit: Int = 20): List<Pan115NoticeItem> {
        val resp = http.getJson(
            url = Pan115Config.HOME_BASE,
            referer = Pan115Config.CHAT_REFERER,
            query = mapOf(
                "ct" to "notice",
                "ac" to "ls",
                "type" to "sys_notice",
                "set_read" to "0",
                "start" to start.coerceAtLeast(0).toString(),
                "limit" to limit.coerceIn(1, 50).toString(),
            ),
            checkState = false,
        )
        return extractList(resp).mapNotNull { Pan115ChatParsers.parseNoticeItem(it, "系统通知") }
    }

    suspend fun listGeneralNotices(start: Int = 0, limit: Int = 20): List<Pan115NoticeItem> {
        val resp = http.getJson(
            url = Pan115Config.API_CHAT_NOTICES_GETS,
            referer = Pan115Config.CHAT_REFERER,
            query = mapOf(
                "start" to start.coerceAtLeast(0).toString(),
                "limit" to limit.coerceIn(1, 50).toString(),
            ),
            checkState = false,
        )
        return extractList(resp).mapNotNull { Pan115ChatParsers.parseNoticeItem(it, "我聊通知") }
    }

    private fun extractList(resp: JsonObject): List<JsonObject> {
        val directList = resp["list"] as? JsonArray
        if (directList != null) return directList.mapNotNull { it as? JsonObject }
        val dataArr = resp["data"] as? JsonArray
        if (dataArr != null) return dataArr.mapNotNull { it as? JsonObject }
        val dataObj = resp["data"] as? JsonObject
        if (dataObj != null) {
            val nested = (dataObj["list"] as? JsonArray) ?: (dataObj["items"] as? JsonArray) ?: (dataObj["channels"] as? JsonArray)
            if (nested != null) return nested.mapNotNull { it as? JsonObject }
        }
        return emptyList()
    }
}
