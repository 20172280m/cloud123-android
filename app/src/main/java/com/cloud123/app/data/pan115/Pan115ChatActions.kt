package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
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

// 115 chat/m_send forwards the entire original message. snap_id is only used for saving to drive.
internal fun forwardForm(msg: Pan115ChatMessage, recipient: String, self: String, now: Long): List<Pair<String, String>> {
    val id = Regex("[1-9][0-9]*")
    require(!msg.isSelf && !msg.recalled && msg.type == Pan115ChatMsgType.FILE && msg.files.isNotEmpty() &&
        id.matches(msg.mid) && id.matches(msg.fromId) && msg.fromId != self) { "该文件消息无法转发" }
    require(id.matches(recipient) && recipient != self && recipient != msg.contactId && recipient != msg.fromId) {
        "请选择另一位老乡"
    }
    return listOf(
        "contact_id" to recipient, "from" to "0", "session_id" to now.toString(),
        "from_contact" to msg.fromId, "mids" to msg.mid,
    )
}

internal fun requireForwarded(response: JsonObject, recipient: String) {
    val data = response["data"] as? JsonObject
    if (("state" in response && !pan115Flag(response, "state")) || (data != null && pan115Flag(data, "deny"))) {
        throw ApiException("115 拒绝了这次转发")
    }
    val contacts = data?.get("contacts_map") as? JsonObject
    val result = (contacts?.get(recipient) as? JsonArray)?.singleOrNull() as? JsonObject
        ?: throw ApiException("115 未确认转发结果，请先核对目标会话")
    val code = Pan115Mappers.directString(result, "code")
    if (!pan115Flag(result, "state") || pan115Flag(result, "deny") || (code != null && code != "0")) {
        throw ApiException(Pan115Mappers.directString(result, "message") ?: "115 未能将消息转发给该老乡")
    }
}
