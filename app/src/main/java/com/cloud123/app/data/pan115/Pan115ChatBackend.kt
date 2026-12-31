package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.FileCategory
import com.cloud123.app.core.Pan115Config
import com.cloud123.app.core.fileCategoryOf
import com.cloud123.app.data.remote.Pan115HttpClient
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom

/** 115 聊天记录搜索分页结果。 */
data class Pan115ChatSearchResult(
    val messages: List<Pan115ChatMessage>,
    val nextCursor: String? = null,
    val hasMore: Boolean = false,
)

/**
 * 115「老乡」（网页端 `https://115.com/chat`）原生数据后端。
 * 复用现有 115 Cookie（`UID`/`CID`/`SEID`/`KID`）访问 `pmsg.115.com`、`msg.115.com`、`home.115.com`。
 */
open class Pan115ChatBackend(
    private val http: Pan115HttpClient,
    private val userIdProvider: () -> String,
    private val pickCodeResolver: suspend (PanFile) -> String = { it.s3KeyFlag },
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
        val rows = chatRows(resp)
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
        val me = currentUserId()
        return chatRows(resp).mapNotNull { Pan115ChatParsers.parseFriend(it, me) }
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
        return chatRows(resp).mapNotNull(Pan115ChatParsers::parseGroup)
    }

    suspend fun searchUsers(keyword: String): List<Pan115Friend> {
        val kw = keyword.trim()
        if (kw.isEmpty()) return emptyList()
        val resp = http.getJson(
            url = Pan115Config.API_CHAT_FRIEND_SEARCH,
            referer = Pan115Config.CHAT_REFERER,
            query = mapOf("keyword" to kw),
        )
        return chatRows(resp).mapNotNull(Pan115ChatParsers::parseFriend)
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
        val me = currentUserId()
        return chatRows(resp).mapNotNull { Pan115ChatParsers.parseFriendRequest(it, me) }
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

    suspend fun searchHistory(contactId: String, keyword: String, limit: Int = 25): List<Pan115ChatMessage> =
        searchHistoryPage(contactId = contactId, keyword = keyword, limit = limit).messages

    /**
     * 按 115 网页端 `message_history/search` 实际契约查询（关键词参数名为 `key`，携带 `order=0` 与可选游标 `cursor`）。
     */
    suspend fun searchHistoryPage(
        contactId: String,
        keyword: String,
        limit: Int = 25,
        cursor: String? = null,
    ): Pan115ChatSearchResult {
        val kw = keyword.trim()
        if (kw.isEmpty()) return Pan115ChatSearchResult(emptyList())
        val query = buildSearchHistoryQuery(
            contactId = contactId,
            keyword = kw,
            limit = limit,
            cursor = cursor,
        )
        val resp = http.getJson(
            url = Pan115Config.API_CHAT_SEARCH,
            referer = Pan115Config.CHAT_REFERER,
            query = query,
        )
        return parseSearchHistoryResponse(resp = resp, contactId = contactId, currentUserId = currentUserId())
    }

    internal companion object {
        fun buildSearchHistoryQuery(
            contactId: String,
            keyword: String,
            limit: Int = 25,
            cursor: String? = null,
        ): Map<String, String> = buildMap {
            put("contact_id", contactId)
            put("key", keyword.trim())
            put("limit", limit.coerceIn(1, 100).toString())
            put("order", "0")
            if (!cursor.isNullOrBlank()) {
                put("cursor", cursor)
            }
        }

        fun parseSearchHistoryResponse(
            resp: JsonObject,
            contactId: String,
            currentUserId: String,
        ): Pan115ChatSearchResult {
            val data = resp["data"] as? JsonObject
            val rows = when {
                resp["list"] is JsonArray -> (resp["list"] as JsonArray).mapNotNull { it as? JsonObject }
                resp["data"] is JsonArray -> (resp["data"] as JsonArray).mapNotNull { it as? JsonObject }
                data?.get("list") is JsonArray -> (data["list"] as JsonArray).mapNotNull { it as? JsonObject }
                data?.get("items") is JsonArray -> (data["items"] as JsonArray).mapNotNull { it as? JsonObject }
                else -> emptyList()
            }
            val messages = rows.mapNotNull { Pan115ChatParsers.parseMessage(it, contactId, currentUserId) }
            val nextCursor = data?.let { Pan115Mappers.directString(it, "next_cursor") }?.takeIf { it.isNotBlank() }
            val hasMoreFlag = data?.let {
                val hasMoreStr = it["has_more"]?.toString()?.trim('"')
                val leftStr = it["left"]?.toString()?.trim('"')
                (Pan115Mappers.directInt(it, "has_more") ?: 0) > 0 ||
                    hasMoreStr == "true" ||
                    (Pan115Mappers.directInt(it, "left") ?: 0) > 0 ||
                    leftStr == "true"
            } ?: false
            return Pan115ChatSearchResult(
                messages = messages,
                nextCursor = nextCursor,
                hasMore = hasMoreFlag && nextCursor != null,
            )
        }

        internal fun fileTypeToken(file: PanFile): String {
            if (file.isFolder) return "folder"
            val name = file.name.trim()
            val dot = name.lastIndexOf('.')
            return if (dot > 0 && dot < name.lastIndex) name.substring(dot + 1).lowercase(Locale.ROOT) else ""
        }

        fun buildSendFilesPayload(filesWithPickCodes: List<Pair<PanFile, String>>): String = buildJsonObject {
            putJsonArray("file") {
                filesWithPickCodes.forEach { (file, pickCode) ->
                    addJsonObject {
                        put("pickcode", pickCode)
                        // 对齐 115 网页端发送契约：文件夹 pid 为自身 cid、t="folder"、省略空 sha1、非视频 video=-1
                        val pid = if (file.isFolder) file.id else file.parentId
                        put("pid", Pan115Mappers.normalizeParentId(pid))
                        put("t", fileTypeToken(file))
                        put("n", file.name)
                        put("s", if (file.isFolder) 0L else file.size.coerceAtLeast(0L))
                        put("folder", if (file.isFolder) 1 else 0)
                        val sha1 = file.etag.trim()
                        if (!file.isFolder && sha1.isNotEmpty()) {
                            put("sha1", sha1)
                        }
                        put("video", if (!file.isFolder && fileCategoryOf(file.name) == FileCategory.VIDEO) 1 else -1)
                    }
                }
            }
        }.toString()

        const val MAX_FILES_PER_MESSAGE = 10
        const val FILE_BATCH_MIN_DELAY_MS = 1_200L
        const val FILE_BATCH_MAX_DELAY_MS = 2_000L

        fun nextFileBatchDelayMs(): Long =
            ThreadLocalRandom.current().nextLong(FILE_BATCH_MIN_DELAY_MS, FILE_BATCH_MAX_DELAY_MS + 1L)
    }

    open suspend fun sendText(contactId: String, text: String): String {
        val clean = text.trim()
        require(clean.isNotEmpty()) { "消息内容不能为空" }
        val payload = buildJsonObject { put("b", encode115Faces(clean)) }.toString()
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

    /** 一次性预解析全部文件/文件夹的 115 `pickCode`，避免群发时对每个成员重复查文件详情。 */
    open suspend fun resolveFilesPickCodes(files: List<PanFile>): List<Pair<PanFile, String>> {
        require(files.isNotEmpty()) { "请至少选择一个文件或文件夹" }
        return files.map { file ->
            val pickCode = file.s3KeyFlag.trim().ifBlank { pickCodeResolver(file).trim() }
            if (pickCode.isBlank()) {
                val kind = if (file.isFolder) "文件夹" else "文件"
                throw ApiException("${kind}「${file.name}」缺少 115 pickCode，无法发送")
            }
            file.copy(s3KeyFlag = pickCode) to pickCode
        }
    }

    /** 使用已预解析的 `pickCode` 列表发送 115 文件/文件夹（多于 10 项分批发送，批间随机延时 1.2~2.0 秒防风控）。 */
    open suspend fun sendResolvedFiles(
        contactId: String,
        resolved: List<Pair<PanFile, String>>,
        batchDelayMsProvider: () -> Long = ::nextFileBatchDelayMs,
    ): String {
        require(resolved.isNotEmpty()) { "请至少选择一个文件或文件夹" }
        val batches = resolved.chunked(MAX_FILES_PER_MESSAGE)
        var lastMid = ""
        batches.forEachIndexed { idx, batch ->
            val payload = buildSendFilesPayload(batch)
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
            lastMid = data?.let { Pan115Mappers.directString(it, "mid") } ?: Pan115Mappers.directString(resp, "mid").orEmpty()
            if (idx < batches.lastIndex) {
                val waitMs = batchDelayMsProvider().coerceAtLeast(0L)
                if (waitMs > 0L) delay(waitMs)
            }
        }
        return lastMid
    }

    /** 发送 115 网盘文件或文件夹（支持多选分批，缺失 `pickCode` 时按需调用解析器补齐）。 */
    open suspend fun sendFiles(contactId: String, files: List<PanFile>): String {
        val resolved = resolveFilesPickCodes(files)
        return sendResolvedFiles(contactId, resolved)
    }

    suspend fun forwardFiles(msg: Pan115ChatMessage, recipient: String) {
        val response = http.postForm(
            url = Pan115Config.API_CHAT_FORWARD,
            referer = Pan115Config.CHAT_REFERER,
            form = forwardForm(msg, recipient, currentUserId(), System.currentTimeMillis()),
        )
        requireForwarded(response, recipient)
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
            "target" to "U_1_" + Pan115Mappers.normalizeParentId(targetFolderId),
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
        return chatRows(resp).mapNotNull(Pan115ChatParsers::parseNoticeChannel).distinctBy { it.id }
    }

    suspend fun listSystemNotices(start: Int = 0, limit: Int = 20): List<Pan115NoticeItem> {
        val resp = http.getJson(
            url = Pan115Config.API_CHAT_SYSTEM_NOTICES,
            referer = Pan115Config.CHAT_REFERER,
            query = mapOf(
                "ct" to "notice",
                "ac" to "ls",
                "type" to "sys_notice",
                "set_read" to "0",
                "start" to start.coerceAtLeast(0).toString(),
                "limit" to limit.coerceIn(1, 50).toString(),
            ),
        )
        return parseNotices(resp, "系统通知")
    }

    suspend fun listGeneralNotices(start: Int = 0, limit: Int = 20): List<Pan115NoticeItem> {
        val resp = http.getJson(
            url = Pan115Config.API_CHAT_NOTICES_GETS,
            referer = Pan115Config.CHAT_REFERER,
            query = mapOf(
                "start" to start.coerceAtLeast(0).toString(),
                "limit" to limit.coerceIn(1, 50).toString(),
            ),
        )
        return parseNotices(resp, "我聊通知")
    }

    private fun parseNotices(response: JsonObject, category: String): List<Pan115NoticeItem> {
        val rows = noticeRows(response)
        val items = rows.mapNotNull { Pan115ChatParsers.parseNoticeItem(it, category) }
        if (rows.isNotEmpty() && items.isEmpty()) throw ApiException("115 通知字段无法识别")
        return items
    }
}

// Only descend through collection envelopes. An empty list must not pick up unrelated metadata.
private fun chatCollection(obj: JsonObject, depth: Int = 0): JsonArray? {
    if (depth > 5) return null
    for (key in listOf("list", "items", "rows", "records", "channels", "notices", "notice", "data", "result")) {
        when (val value = obj[key]) {
            is JsonArray -> return value
            is JsonObject -> chatCollection(value, depth + 1)?.let { return it }
            else -> Unit
        }
    }
    return null
}

internal fun chatRows(obj: JsonObject): List<JsonObject> = chatCollection(obj).orEmpty().filterIsInstance<JsonObject>()

internal fun noticeRows(obj: JsonObject): List<JsonObject> {
    if ("state" in obj && !pan115Flag(obj, "state")) throw ApiException("115 通知请求失败")
    val rows = chatCollection(obj) ?: throw ApiException("115 未返回通知列表")
    return rows.filterIsInstance<JsonObject>().also {
        if (rows.isNotEmpty() && it.isEmpty()) throw ApiException("115 通知格式异常")
    }
}
