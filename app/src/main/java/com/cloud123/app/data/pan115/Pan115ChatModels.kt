package com.cloud123.app.data.pan115

import com.cloud123.app.core.Pan115Config
import com.cloud123.app.data.remote.JsonDeep
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

data class Pan115Conversation(
    val contactId: String,
    val name: String,
    val avatar: String = "",
    val isGroup: Boolean = false,
    val isSystem: Boolean = false,
    val unreadCount: Int = 0,
    val isPinned: Boolean = false,
    val isMuted: Boolean = false,
    val lastMessagePreview: String = "",
    val lastMessageTimeMs: Long = 0L,
    val lastReadMid: String = "",
)

data class Pan115Friend(
    val uid: String,
    val name: String,
    val noteName: String = "",
    val avatar: String = "",
) {
    val displayName: String get() = noteName.ifBlank { name }.ifBlank { "老乡 $uid" }
}

data class Pan115FriendRequest(
    val uid: String,
    val name: String,
    val avatar: String = "",
    val context: String = "",
    val status: Int = 0,
    val timeMs: Long = 0L,
)

/** check_list includes handled requests. Reconcile it with the current address book before counting. */
internal fun pendingFriendRequests(
    rows: List<Pan115FriendRequest>, friends: List<Pan115Friend>, accepted: Set<String>,
): List<Pan115FriendRequest> {
    val known = friends.mapTo(accepted.toMutableSet()) { it.uid }
    return rows.sortedWith(compareByDescending<Pan115FriendRequest> { it.timeMs }.thenBy { it.status == 0 })
        .distinctBy { it.uid }.filter { it.status == 0 && it.uid !in known }
}

internal fun List<Pan115Conversation>.afterSend(
    target: Pan115Conversation, preview: String, now: Long,
): List<Pan115Conversation> {
    val latest = (firstOrNull { it.contactId == target.contactId } ?: target).copy(
        unreadCount = 0, lastMessagePreview = preview, lastMessageTimeMs = now,
    )
    return (listOf(latest) + filterNot { it.contactId == target.contactId }).sortedByDescending { it.isPinned }
}

data class Pan115Group(
    val tid: String,
    val name: String,
    val avatar: String = "",
    val memberCount: Int = 0,
) {
    val contactId: String get() = if (tid.startsWith("T")) tid else "T$tid"
}

data class Pan115ChatFile(
    val snapId: String = "",
    val pickCode: String = "",
    val parentId: String = "0",
    val name: String,
    val size: Long = 0L,
    val isFolder: Boolean = false,
    val sha1: String = "",
    val isVideo: Boolean = false,
)

enum class Pan115ChatMsgType { TEXT, IMAGE, FILE, EMOJI, SYSTEM, UNKNOWN }

data class Pan115ChatMessage(
    val mid: String,
    val contactId: String,
    val fromId: String,
    val fromName: String = "",
    val fromAvatar: String = "",
    val isSelf: Boolean = false,
    val type: Pan115ChatMsgType = Pan115ChatMsgType.TEXT,
    val text: String = "",
    val imageUrl: String = "",
    val emojiUrl: String = "",
    val emojiId: String = "",
    val inlineFaces: String = "",
    val files: List<Pan115ChatFile> = emptyList(),
    val sendTimeMs: Long = 0L,
    val recalled: Boolean = false,
)

data class Pan115NoticeChannel(
    val id: String,
    val title: String,
    val summary: String = "",
    val unreadCount: Int = 0,
    val timeMs: Long = 0L,
)

data class Pan115NoticeItem(
    val id: String,
    val title: String,
    val content: String,
    val timeMs: Long = 0L,
    val category: String = "",
    val isRead: Boolean = false,
)

internal object Pan115ChatParsers {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun parseConversation(obj: JsonObject): Pan115Conversation? {
        val cid = (Pan115Mappers.directString(obj, "c_id")
            ?: Pan115Mappers.directString(obj, "contact_id")
            ?: return null).trim()
        if (cid.isEmpty()) return null
        val isGroup = cid.startsWith("T") || (Pan115Mappers.directInt(obj, "type") == 2)
        val isSystem = cid == "S" || cid == "0" || cid.startsWith("SYS", ignoreCase = true)
        val name = Pan115Mappers.directString(obj, "c_n")
            ?: Pan115Mappers.directString(obj, "contact_name")
            ?: Pan115Mappers.directString(obj, "b_name")
            ?: Pan115Mappers.directString(obj, "name")
            ?: if (isGroup) "群聊 $cid" else "老乡 $cid"
        val avatar = (Pan115Mappers.directString(obj, "face_l")
            ?: Pan115Mappers.directString(obj, "face_m")
            ?: Pan115Mappers.directString(obj, "face_s")
            ?: Pan115Mappers.directString(obj, "avatar")).orEmpty()
            .ifBlank {
                if (isGroup) "${Pan115Config.PMSG_BASE}/api/1.0/app/1.0/round_table/face?tid=${cid.removePrefix("T")}" else ""
            }
        val preview = parsePreview(obj["m_b"] ?: obj["last_message"] ?: obj["body"] ?: obj["msg"] ?: obj["b"]).trim()
        val timeRaw = Pan115Mappers.directString(obj, "send_time")
            ?: Pan115Mappers.directString(obj, "m_t")
            ?: Pan115Mappers.directString(obj, "last_time")
            ?: Pan115Mappers.directString(obj, "time")
        return Pan115Conversation(
            contactId = cid,
            name = name,
            avatar = avatar,
            isGroup = isGroup,
            isSystem = isSystem,
            unreadCount = (Pan115Mappers.directInt(obj, "n") ?: Pan115Mappers.directInt(obj, "unread") ?: 0).coerceAtLeast(0),
            isPinned = (Pan115Mappers.directInt(obj, "f") ?: Pan115Mappers.directInt(obj, "fix") ?: Pan115Mappers.directInt(obj, "fix_contacts") ?: 0) == 1,
            isMuted = (Pan115Mappers.directInt(obj, "d_n") ?: Pan115Mappers.directInt(obj, "d") ?: Pan115Mappers.directInt(obj, "deny") ?: Pan115Mappers.directInt(obj, "deny_notify") ?: 0) == 1,
            lastMessagePreview = preview,
            lastMessageTimeMs = Pan115Mappers.parseAnyTimestampMs(timeRaw),
            lastReadMid = Pan115Mappers.directString(obj, "r_m").orEmpty(),
        )
    }

    private fun otherUid(obj: JsonObject, self: String): String? =
        sequenceOf("uid", "fid", "user_id").mapNotNull { Pan115Mappers.directString(obj, it)?.trim() }
            .firstOrNull { it.isNotBlank() && it != "0" && it != self }

    fun parseFriend(obj: JsonObject, self: String = ""): Pan115Friend? {
        val uid = otherUid(obj, self) ?: return null
        val name = (Pan115Mappers.directString(obj, "name")
            ?: Pan115Mappers.directString(obj, "user_name")
            ?: Pan115Mappers.directString(obj, "friend_name")).orEmpty()
        val note = (Pan115Mappers.directString(obj, "note_name")
            ?: Pan115Mappers.directString(obj, "b_name")).orEmpty()
        val avatar = (Pan115Mappers.directString(obj, "face_l")
            ?: Pan115Mappers.directString(obj, "face_m")
            ?: Pan115Mappers.directString(obj, "face_s")
            ?: Pan115Mappers.directString(obj, "face")).orEmpty()
        return Pan115Friend(uid = uid, name = name, noteName = note, avatar = avatar)
    }

    fun parseFriendRequest(obj: JsonObject, self: String = ""): Pan115FriendRequest? {
        val uid = otherUid(obj, self) ?: return null
        return Pan115FriendRequest(
            uid = uid,
            name = (Pan115Mappers.directString(obj, "name")
                ?: Pan115Mappers.directString(obj, "user_name")
                ?: Pan115Mappers.directString(obj, "friend_name")).orEmpty().ifBlank { "用户 $uid" },
            avatar = (Pan115Mappers.directString(obj, "face_m")
                ?: Pan115Mappers.directString(obj, "face_s")
                ?: Pan115Mappers.directString(obj, "face")).orEmpty(),
            context = (Pan115Mappers.directString(obj, "context")
                ?: Pan115Mappers.directString(obj, "remark")
                ?: Pan115Mappers.directString(obj, "msg")).orEmpty(),
            status = Pan115Mappers.directInt(obj, "status") ?: 0,
            timeMs = Pan115Mappers.parseAnyTimestampMs(
                Pan115Mappers.directString(obj, "t") ?: Pan115Mappers.directString(obj, "time"),
            ),
        )
    }

    fun parseGroup(obj: JsonObject): Pan115Group? {
        val rawTid = (Pan115Mappers.directString(obj, "tid")
            ?: Pan115Mappers.directString(obj, "id")
            ?: Pan115Mappers.directString(obj, "c_id")
            ?: return null).trim().removePrefix("T")
        if (rawTid.isEmpty()) return null
        val name = (Pan115Mappers.directString(obj, "tname")
            ?: Pan115Mappers.directString(obj, "name")
            ?: Pan115Mappers.directString(obj, "c_n")).orEmpty().ifBlank { "群聊 $rawTid" }
        val avatar = (Pan115Mappers.directString(obj, "face")
            ?: Pan115Mappers.directString(obj, "face_l")
            ?: Pan115Mappers.directString(obj, "avatar")).orEmpty()
            .ifBlank { "${Pan115Config.PMSG_BASE}/api/1.0/app/1.0/round_table/face?tid=$rawTid" }
        return Pan115Group(
            tid = rawTid,
            name = name,
            avatar = avatar,
            memberCount = (Pan115Mappers.directInt(obj, "member_num")
                ?: Pan115Mappers.directInt(obj, "member_count")
                ?: Pan115Mappers.directInt(obj, "count") ?: 0).coerceAtLeast(0),
        )
    }

    fun parseMessage(obj: JsonObject, contactId: String, currentUserId: String): Pan115ChatMessage? {
        val mid = (Pan115Mappers.directString(obj, "mid")
            ?: Pan115Mappers.directString(obj, "id")
            ?: return null).trim()
        val fromId = (Pan115Mappers.directString(obj, "sender_id")
            ?: Pan115Mappers.directString(obj, "from")
            ?: Pan115Mappers.directString(obj, "from_id")
            ?: Pan115Mappers.directString(obj, "uid")).orEmpty()
        val isSelf = currentUserId.isNotBlank() && fromId == currentUserId
        val fromName = (Pan115Mappers.directString(obj, "from_name")
            ?: Pan115Mappers.directString(obj, "n")
            ?: Pan115Mappers.directString(obj, "user_name")).orEmpty()
        val fromAvatar = (Pan115Mappers.directString(obj, "face_s")
            ?: Pan115Mappers.directString(obj, "face_m")
            ?: Pan115Mappers.directString(obj, "avatar")).orEmpty()
        val sendTimeMs = Pan115Mappers.parseAnyTimestampMs(
            Pan115Mappers.directString(obj, "send_time")
                ?: Pan115Mappers.directString(obj, "t")
                ?: Pan115Mappers.directString(obj, "create_time")
                ?: Pan115Mappers.directString(obj, "time"),
        )
        val recalled = (Pan115Mappers.directInt(obj, "del") ?: 0) == 2 ||
            (Pan115Mappers.directInt(obj, "status") ?: 0) == 2
        val rawBody = obj["body"] ?: obj["b"] ?: obj["message"] ?: obj["content"] ?: obj["msg"]
        val parsedObj = unwrapMessageBody(rawBody)

        if (recalled || ((parsedObj?.get("n") as? JsonObject)?.let { Pan115Mappers.directString(it, "t") == "takeback" } == true)) {
            return Pan115ChatMessage(
                mid = mid,
                contactId = contactId,
                fromId = fromId,
                fromName = fromName,
                fromAvatar = fromAvatar,
                isSelf = isSelf,
                type = Pan115ChatMsgType.SYSTEM,
                text = if (isSelf) "你撤回了一条消息" else "对方撤回了一条消息",
                sendTimeMs = sendTimeMs,
                recalled = true,
            )
        }

        if (parsedObj != null) {
            val filesArr = (parsedObj["file"] as? JsonArray)
                ?: (parsedObj["files"] as? JsonArray)
                ?: (parsedObj["files_115"] as? JsonArray)
            if (filesArr != null && filesArr.isNotEmpty()) {
                val files = filesArr.mapNotNull { (it as? JsonObject)?.let(::parseChatFile) }
                if (files.isNotEmpty()) {
                    return Pan115ChatMessage(
                        mid = mid,
                        contactId = contactId,
                        fromId = fromId,
                        fromName = fromName,
                        fromAvatar = fromAvatar,
                        isSelf = isSelf,
                        type = Pan115ChatMsgType.FILE,
                        text = files.joinToString("、") { it.name },
                        files = files,
                        sendTimeMs = sendTimeMs,
                    )
                }
            }
            val bodyText = (Pan115Mappers.directString(parsedObj, "b")
                ?: Pan115Mappers.directString(parsedObj, "text")
                ?: Pan115Mappers.directString(parsedObj, "content")).orEmpty().trim()
            val emoji = chatSmiley(parsedObj, bodyText)
            val image = listOf("image", "images", "package", "img", "url").firstNotNullOfOrNull {
                chatImage(parsedObj[it]).takeIf(String::isNotEmpty)
            }.orEmpty()
            if (emoji != null || image.isNotEmpty()) {
                return Pan115ChatMessage(
                    mid = mid, contactId = contactId, fromId = fromId, fromName = fromName,
                    fromAvatar = fromAvatar, isSelf = isSelf, sendTimeMs = sendTimeMs,
                    type = if (emoji == null) Pan115ChatMsgType.IMAGE else Pan115ChatMsgType.EMOJI,
                    text = displaySmileys(bodyText).ifBlank { emoji?.label ?: "[图片]" },
                    imageUrl = image, emojiUrl = emoji?.url.orEmpty(), emojiId = emoji?.id.orEmpty(),
                )
            }
            val cardObj = parsedObj["card"] as? JsonObject
            if (cardObj != null) {
                val cardTitle = Pan115Mappers.directString(cardObj, "title").orEmpty().trim()
                val cardDesc = Pan115Mappers.directString(cardObj, "desc").orEmpty().trim()
                val cardText = listOf(cardTitle, cardDesc).filter { it.isNotEmpty() }.joinToString("\n")
                if (cardText.isNotEmpty()) {
                    return Pan115ChatMessage(
                        mid = mid,
                        contactId = contactId,
                        fromId = fromId,
                        fromName = fromName,
                        fromAvatar = fromAvatar,
                        isSelf = isSelf,
                        type = Pan115ChatMsgType.TEXT,
                        text = cardText,
                        sendTimeMs = sendTimeMs,
                    )
                }
            }
            if (!bodyText.isNullOrBlank()) {
                return Pan115ChatMessage(
                    mid = mid,
                    contactId = contactId,
                    fromId = fromId,
                    fromName = fromName,
                    fromAvatar = fromAvatar,
                    isSelf = isSelf,
                    type = Pan115ChatMsgType.TEXT,
                    text = displaySmileys(bodyText),
                    inlineFaces = bodyText.takeIf { smileyToken.containsMatchIn(it) }.orEmpty(),
                    sendTimeMs = sendTimeMs,
                )
            }
            val noticeObj = parsedObj["n"] as? JsonObject
            val tip = noticeObj?.let { Pan115Mappers.directString(it, "msg") ?: Pan115Mappers.directString(it, "b") }
                ?: Pan115Mappers.directString(parsedObj, "tip")
                ?: Pan115Mappers.directString(parsedObj, "notice")
            if (!tip.isNullOrBlank()) {
                return Pan115ChatMessage(
                    mid = mid,
                    contactId = contactId,
                    fromId = fromId,
                    fromName = fromName,
                    fromAvatar = fromAvatar,
                    isSelf = isSelf,
                    type = Pan115ChatMsgType.SYSTEM,
                    text = tip.trim(),
                    sendTimeMs = sendTimeMs,
                )
            }
        }

        val plain = (rawBody as? JsonPrimitive)?.contentOrNull.orEmpty()
        return Pan115ChatMessage(
            mid = mid,
            contactId = contactId,
            fromId = fromId,
            fromName = fromName,
            fromAvatar = fromAvatar,
            isSelf = isSelf,
            type = if (plain.isNotBlank()) Pan115ChatMsgType.TEXT else Pan115ChatMsgType.UNKNOWN,
            text = displaySmileys(plain).ifBlank { "[暂不支持的消息类型]" },
            sendTimeMs = sendTimeMs,
        )
    }

    fun parseChatFile(obj: JsonObject): Pan115ChatFile? {
        val name = (Pan115Mappers.directString(obj, "n")
            ?: Pan115Mappers.directString(obj, "file_name")
            ?: Pan115Mappers.directString(obj, "name")
            ?: return null)
        val isFolder = (Pan115Mappers.directInt(obj, "folder")
            ?: Pan115Mappers.directInt(obj, "is_folder") ?: 0) == 1
        val snapId = (Pan115Mappers.directString(obj, "snap_id")
            ?: Pan115Mappers.directString(obj, "id")
            ?: Pan115Mappers.directString(obj, "fid")).orEmpty()
        val pickCode = (Pan115Mappers.directString(obj, "pickcode")
            ?: Pan115Mappers.directString(obj, "pick_code")
            ?: Pan115Mappers.directString(obj, "pc")).orEmpty()
        val size = (Pan115Mappers.directLong(obj, "s")
            ?: Pan115Mappers.directLong(obj, "file_size")
            ?: Pan115Mappers.directLong(obj, "size") ?: 0L).coerceAtLeast(0L)
        return Pan115ChatFile(
            snapId = snapId,
            pickCode = pickCode,
            parentId = Pan115Mappers.normalizeParentId(Pan115Mappers.directString(obj, "pid") ?: Pan115Mappers.directString(obj, "parent_id")),
            name = name,
            size = if (isFolder) 0L else size,
            isFolder = isFolder,
            sha1 = (Pan115Mappers.directString(obj, "sha1") ?: Pan115Mappers.directString(obj, "sha")).orEmpty(),
            isVideo = (Pan115Mappers.directInt(obj, "video") ?: Pan115Mappers.directInt(obj, "is_video") ?: 0) == 1,
        )
    }

    fun parseNoticeChannel(obj: JsonObject): Pan115NoticeChannel? {
        val id = (Pan115Mappers.directString(obj, "contact_id")
            ?: Pan115Mappers.directString(obj, "id")
            ?: Pan115Mappers.directString(obj, "type")
            ?: Pan115Mappers.directString(obj, "channel")
            ?: return null)
        val title = (Pan115Mappers.directString(obj, "name")
            ?: Pan115Mappers.directString(obj, "title")
            ?: when (id) {
                "N52", "sys_notice" -> "系统通知"
                "N55", "campaign" -> "活动通知"
                "N901001" -> "日程提醒"
                else -> id
            })
        return Pan115NoticeChannel(
            id = id,
            title = title,
            summary = (Pan115Mappers.directString(obj, "content")
                ?: Pan115Mappers.directString(obj, "desc")
                ?: Pan115Mappers.directString(obj, "msg")).orEmpty(),
            unreadCount = (Pan115Mappers.directInt(obj, "unread")
                ?: Pan115Mappers.directInt(obj, "count") ?: 0).coerceAtLeast(0),
            timeMs = Pan115Mappers.parseAnyTimestampMs(
                Pan115Mappers.directString(obj, "time") ?: Pan115Mappers.directString(obj, "t"),
            ),
        )
    }

    fun parseNoticeItem(obj: JsonObject, category: String = ""): Pan115NoticeItem? {
        val id = (Pan115Mappers.directString(obj, "notice_id")
            ?: Pan115Mappers.directString(obj, "tid")?.let { tid ->
                // The home service groups replies by thread. Distinguish replies within the thread.
                listOfNotNull(tid, Pan115Mappers.directString(obj, "pid"), Pan115Mappers.directString(obj, "create_time")).joinToString(":")
            }
            ?: Pan115Mappers.directString(obj, "nid")
            ?: Pan115Mappers.directString(obj, "id")
            ?: Pan115Mappers.directString(obj, "mid")
            ?: return null)
        val title = (Pan115Mappers.directString(obj, "subject")
            ?: Pan115Mappers.directString(obj, "title")
            ?: Pan115Mappers.directString(obj, "name")
            ?: Pan115Mappers.directString(obj, "user_name")
            ?: category.ifBlank { "系统通知" })
        val content = (Pan115Mappers.directString(obj, "body")
            ?: JsonDeep.findString(obj["body"], listOf("b", "content", "text", "msg"))
            ?: Pan115Mappers.directString(obj, "content")
            ?: Pan115Mappers.directString(obj, "msg")
            ?: Pan115Mappers.directString(obj, "message")
            ?: Pan115Mappers.directString(obj, "text")
            ?: (obj["elements"] as? JsonArray)?.filterIsInstance<JsonObject>()?.mapNotNull { element ->
                val part = Pan115Mappers.directString(element, "data")
                    ?: JsonDeep.findString(element["data"], listOf("text", "content", "title", "name", "b"))
                    ?: Pan115Mappers.directString(element, "more_text")
                part?.takeUnless { it.startsWith("http") || it.startsWith("//") || it.startsWith("{") }
            }?.joinToString(" ")).orEmpty()
        return Pan115NoticeItem(
            id = id,
            title = title,
            content = content,
            timeMs = Pan115Mappers.parseAnyTimestampMs(
                Pan115Mappers.directString(obj, "send_time")
                    ?: Pan115Mappers.directString(obj, "create_time")
                    ?: Pan115Mappers.directString(obj, "time")
                    ?: Pan115Mappers.directString(obj, "t"),
            ),
            category = category.ifBlank { Pan115Mappers.directString(obj, "type").orEmpty() },
            isRead = (Pan115Mappers.directInt(obj, "is_read") ?: Pan115Mappers.directInt(obj, "read") ?: 0) == 1,
        )
    }

    private fun unwrapMessageBody(element: JsonElement?): JsonObject? {
        if (element == null) return null
        if (element is JsonObject) return element
        if (element is JsonPrimitive && element.isString) {
            val text = element.content.trim()
            if (text.startsWith("{") && text.endsWith("}")) {
                return runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            }
        }
        return null
    }

    private fun parsePreview(element: JsonElement?): String {
        val obj = unwrapMessageBody(element)
        if (obj != null) {
            val files = (obj["file"] as? JsonArray) ?: (obj["files"] as? JsonArray) ?: (obj["files_115"] as? JsonArray)
            if (files != null && files.isNotEmpty()) {
                val first = (files.firstOrNull() as? JsonObject)?.let {
                    Pan115Mappers.directString(it, "n") ?: Pan115Mappers.directString(it, "file_name")
                }.orEmpty()
                return if (files.size > 1) "[文件] $first 等 ${files.size} 项" else "[文件] $first"
            }
            if (listOf("image", "images", "package", "img").any { it in obj }) return "[图片]"
            val b = Pan115Mappers.directString(obj, "b")
                ?: Pan115Mappers.directString(obj, "text")
                ?: Pan115Mappers.directString(obj, "content")
            if (!b.isNullOrBlank()) return displaySmileys(b)
            if (chatSmiley(obj, "") != null) return "[表情]"
        }
        return (element as? JsonPrimitive)?.contentOrNull.orEmpty()
    }
}
