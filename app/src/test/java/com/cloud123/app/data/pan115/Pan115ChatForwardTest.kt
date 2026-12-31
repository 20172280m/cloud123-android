package com.cloud123.app.data.pan115

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Pan115ChatForwardTest {
    private fun message(body: String, sender: String = "22", contact: String = "22") =
        Pan115ChatParsers.parseMessage(Json.parseToJsonElement(
            """{"mid":"998877665544332211","sender_id":"$sender","body":$body}"""
        ).jsonObject, contact, "11")!!

    @Test fun forwardsWholeOriginalMessageForEachBubbleIncludingOutgoing() {
        for (body in listOf("""{"b":"你好"}""", """{"b":"{/:开心}"}""", """{"image":"https://img.115.com/a.png"}""",
            """{"file":[{"n":"notes.zip"},{"n":"folder","folder":1}]}""")) {
            for (sender in listOf("11", "22")) {
                val msg = message(body, sender)
                val form = forwardForm(msg, "33", "11", 100L).toMap()
                assertEquals(mapOf("contact_id" to "33", "mids" to msg.mid, "from_contact" to "22",
                    "session_id" to "100", "from" to "0"), form)
            }
        }
    }

    @Test fun singleFileObjectAndMissingSenderDoNotRequireSavingOrResolvingAPickCode() {
        val msg = message("""{"files_115":{"file_name":"相册","folder":1}}""", "")
        assertEquals("相册", msg.files.single().name)
        assertEquals("22", forwardForm(msg, "33", "11", 101L).toMap()["from_contact"])
    }

    @Test fun historyFieldsIdentifySenderSeparatelyFromSourceConversation() {
        val row = Json.parseToJsonElement("""{"mid":"000938","c_id":"T77","f_id":11,"f_n":"自己","from":0,"b":{"file":[{"n":"a.zip"}]}}""").jsonObject
        val message = Pan115ChatParsers.parseMessage(row, "T77", "11")!!
        assertTrue(message.isSelf)
        assertEquals("自己", message.fromName)
        val fields = forwardForm(message, "33", "11", 101L).toMap()
        assertEquals("000938", fields["mids"])
        assertEquals("T77", fields["from_contact"])
    }

    @Test fun excludesNonMessagesAndInvalidIds() {
        val msg = message("""{"b":"你好"}""")
        for (invalid in listOf(msg.copy(type = Pan115ChatMsgType.SYSTEM), msg.copy(type = Pan115ChatMsgType.UNKNOWN),
            msg.copy(recalled = true), msg.copy(mid = ""), msg.copy(contactId = "22,44"))) {
            assertTrue(runCatching { forwardForm(invalid, "33", "11", 101L) }.isFailure)
        }
    }

    @Test fun groupUsesOriginalConversationAndOnePostEvenWithMultipleAttachments() = runBlocking {
        val msg = message("""{"file":[{"n":"a.zip"},{"n":"b.jpg"}]}""", contact = "T77")
        var calls = 0
        forwardChatMessage(msg, "33", "11") { url, form ->
            calls++
            assertEquals("https://pmsg.115.com/api/1.0/web/26.0/chat/m_send", url)
            assertEquals("T77", form.toMap()["from_contact"])
            assertEquals("33", form.toMap()["contact_id"])
            assertEquals(msg.mid, form.toMap()["mids"])
            assertEquals(5, form.size)
            Json.parseToJsonElement("""{"state":true,"data":{"contacts_map":{"33":[{"mid":441}]}}}""").jsonObject
        }
        assertEquals(1, calls)
    }

    @Test fun targetsCombineFriendsAndDirectChatsExcludeSelfSourceAndGroups() {
        val friends = listOf(Pan115Friend("11", "本人"), Pan115Friend("22", "发件人"), Pan115Friend("33", "朋友", "备注"))
        val chats = listOf(Pan115Conversation("33", "昵称"), Pan115Conversation("44", "最近"),
            Pan115Conversation("T5", "群", isGroup = true), Pan115Conversation("77", "系统", isSystem = true))
        val targets = forwardRecipients(message("""{"b":"你好"}"""), "11", friends, chats)
        assertEquals(listOf("33", "44"), targets.map { it.uid })
        assertEquals("备注", targets.first().displayName)
    }

    @Test fun checksAllRowsAndDisplaysPolicyReasonWithoutRetrying() = runBlocking {
        val msg = message("""{"b":"你好"}""")
        var calls = 0
        val error = runCatching {
            forwardChatMessage(msg, "33", "11") { _, _ ->
                calls++
                Json.parseToJsonElement("""{"state":true,"data":{"contacts_map":{"33":[{"state":1},{"state":0,"code":41550024,"deny":{"display_message":"请稍后再发"}}]}}}""").jsonObject
            }
        }.exceptionOrNull()
        assertTrue(error?.message.orEmpty().contains("请稍后再发"))
        assertEquals(1, calls)
    }

    @Test fun acceptsExplicitSuccessButRejectsAmbiguousOrDeniedResults() {
        fun check(raw: String) = requireForwarded(Json.parseToJsonElement(raw).jsonObject, "33")
        check("""{"state":1,"data":{}}""")
        check("""{"state":true,"data":{"contacts_map":{}}}""")
        check("""{"state":true,"data":{"contacts_map":{"33":[{"code":0}]}}}""")
        check("""{"state":true,"data":{"contacts_map":{"33":[{"mid":445},{"mid":446}]}}}""")
        for (row in listOf("{}", """{"state":0}""", """{"state":true,"data":{"deny":{"display_message":"拒绝"}}}""",
            """{"state":true,"data":{"contacts_map":{"33":[{}]}}}""", """{"state":true,"code":41550022}""")) {
            assertTrue(runCatching { check(row) }.isFailure)
        }
    }
}
