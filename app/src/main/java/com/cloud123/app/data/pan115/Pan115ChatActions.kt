package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.Pan115Config
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

internal suspend fun collectFriends(
    pageSize: Int = 100,
    fetch: suspend (Int, Int) -> List<Pan115Friend>,
): List<Pan115Friend> {
    val unique = linkedMapOf<String, Pan115Friend>()
    for (page in 0 until 100) {
        val before = unique.size
        val rows = fetch(page, pageSize)
        for (friend in rows) unique[friend.uid] = friend
        if (rows.size < pageSize || unique.size == before) break
    }
    return unique.values.toList()
}

private val userId = Regex("[1-9][0-9]*")
private val messageId = Regex("[0-9]+")
private val sourceId = Regex("T?[1-9][0-9]*")

internal val Pan115ChatMessage.canForward: Boolean
    get() = !recalled && when (type) {
        Pan115ChatMsgType.FILE -> files.isNotEmpty()
        Pan115ChatMsgType.TEXT, Pan115ChatMsgType.IMAGE, Pan115ChatMsgType.EMOJI -> true
        else -> false
    }

internal val Pan115ChatMessage.forwardPreview: String
    get() = when (type) {
        Pan115ChatMsgType.FILE -> "[文件] " + files.firstOrNull()?.name.orEmpty() +
            if (files.size > 1) " 等 ${files.size} 项" else ""
        Pan115ChatMsgType.IMAGE -> "[图片]"
        Pan115ChatMsgType.EMOJI -> "[表情] $text"
        else -> text
    }

private fun Pan115ChatMessage.acceptsRecipient(uid: String, self: String) =
    userId.matches(uid) && uid != self && uid != contactId && uid != fromId

internal fun forwardRecipients(
    msg: Pan115ChatMessage, self: String, friends: List<Pan115Friend>, chats: List<Pan115Conversation>,
): List<Pan115Friend> {
    val known = friends.associateBy { it.uid }
    val recent = chats.filterNot { it.isGroup || it.isSystem }.map {
        known[it.contactId] ?: Pan115Friend(it.contactId, it.name, avatar = it.avatar)
    }
    return (recent + friends).distinctBy { it.uid }.filter { msg.acceptsRecipient(it.uid, self) }
}

// m_send identifies the original message by conversation + mid, never by sender or drive snapshot.
internal fun forwardForm(msg: Pan115ChatMessage, recipient: String, self: String, now: Long): List<Pair<String, String>> {
    require(msg.canForward) { "该消息无法转发" }
    require(messageId.matches(msg.mid) && sourceId.matches(msg.contactId)) { "原消息编号不完整，请刷新会话后重试" }
    require(msg.acceptsRecipient(recipient, self)) { "请选择另一位老乡" }
    return listOf(
        "contact_id" to recipient, "from" to "0", "session_id" to now.toString(),
        "from_contact" to msg.contactId, "mids" to msg.mid,
    )
}

internal suspend fun forwardChatMessage(
    msg: Pan115ChatMessage, recipient: String, self: String,
    post: suspend (String, List<Pair<String, String>>) -> JsonObject,
) {
    val form = forwardForm(msg, recipient, self, System.currentTimeMillis())
    requireForwarded(post(Pan115Config.API_CHAT_FORWARD, form), recipient)
}

private fun checkForwardStatus(row: JsonObject) {
    val denial = row["deny"] as? JsonObject
    val code = Pan115Mappers.directInt(row, "code") ?: 0
    if (("state" in row && !pan115Flag(row, "state")) || denial != null || pan115Flag(row, "deny") || code != 0) {
        val reason = denial?.let { Pan115Mappers.directString(it, "display_message") }
            ?: Pan115Mappers.directString(row, "message") ?: Pan115Mappers.directString(row, "msg")
            ?: when (code) {
                41550022 -> "115 要求会员权限才能转发"
                41550024 -> "115 限制了发送频率，请稍后重试"
                41550025 -> "成为老乡的时间未达到 115 的发送要求"
                43400012 -> "115 服务繁忙，请稍后重试"
                else -> "115 拒绝了这次转发"
            }
        throw ApiException(reason + if (code == 0) "" else "（$code）", code)
    }
}

internal fun requireForwarded(response: JsonObject, recipient: String) {
    fun unconfirmed(): Nothing = throw ApiException("115 未确认转发结果，请先核对目标会话，避免重复发送")
    val data = response["data"] as? JsonObject
    data?.let(::checkForwardStatus)
    checkForwardStatus(response)
    if (!pan115Flag(response, "state")) unconfirmed()
    // Some responses acknowledge the request as a whole. If a map is present, verify this target.
    if (data == null || "contacts_map" !in data) return
    val contacts = data["contacts_map"] as? JsonObject ?: unconfirmed()
    if (contacts.isEmpty()) return
    val results = contacts[recipient] as? JsonArray ?: unconfirmed()
    if (results.isEmpty()) unconfirmed()
    for (item in results) {
        val row = item as? JsonObject ?: unconfirmed()
        checkForwardStatus(row)
        if (row.isEmpty()) unconfirmed()
    }
}
