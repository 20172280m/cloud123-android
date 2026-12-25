package com.cloud123.app.data.pan115

import com.cloud123.app.model.PanFile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Pan115ChatTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun parsesConversationFriendGroupAndRequest() {
        val convObj = json.parseToJsonElement(
            """{"c_id":"T9876","c_n":"影视交流群","m_b":"{\"b\":\"晚上好\"}","m_t":"1700000100","n":"3","f":"1","d":"0"}""",
        ) as JsonObject
        val conv = Pan115ChatParsers.parseConversation(convObj)
        assertNotNull(conv)
        assertTrue(conv!!.isGroup)
        assertTrue(conv.isPinned)
        assertEquals(3, conv.unreadCount)
        assertEquals("晚上好", conv.lastMessagePreview)
        assertEquals("影视交流群", conv.name)

        val friendObj = json.parseToJsonElement(
            """{"uid":"10086","name":"张三","note_name":"老张","face_s":"https://example.com/a.jpg"}""",
        ) as JsonObject
        val friend = Pan115ChatParsers.parseFriend(friendObj)!!
        assertEquals("老张", friend.displayName)

        val groupObj = json.parseToJsonElement(
            """{"tid":"555","tname":"4K资源组","member_num":"18"}""",
        ) as JsonObject
        val group = Pan115ChatParsers.parseGroup(groupObj)!!
        assertEquals("T555", group.contactId)
        assertEquals(18, group.memberCount)

        val reqObj = json.parseToJsonElement(
            """{"fid":"2001","name":"李四","context":"你好，交个朋友","status":0}""",
        ) as JsonObject
        val req = Pan115ChatParsers.parseFriendRequest(reqObj)!!
        assertEquals("2001", req.uid)
        assertEquals("你好，交个朋友", req.context)
    }

    @Test
    fun parsesTextAndFileMessages() {
        val textMsgObj = json.parseToJsonElement(
            """{"mid":"101","from":"1000","t":"1700000200","b":"{\"b\":\"hello 115\"}"}""",
        ) as JsonObject
        val textMsg = Pan115ChatParsers.parseMessage(textMsgObj, "2000", "1000")!!
        assertTrue(textMsg.isSelf)
        assertEquals(Pan115ChatMsgType.TEXT, textMsg.type)
        assertEquals("hello 115", textMsg.text)

        val fileMsgObj = json.parseToJsonElement(
            """{"mid":"102","from":"2000","from_name":"老王","t":"1700000300","b":{"file":[{"snap_id":"9988","pickcode":"pcabc","n":"Movie.mkv","s":"1048576","folder":0,"sha1":"AABB"}]}}""",
        ) as JsonObject
        val fileMsg = Pan115ChatParsers.parseMessage(fileMsgObj, "2000", "1000")!!
        assertFalse(fileMsg.isSelf)
        assertEquals(Pan115ChatMsgType.FILE, fileMsg.type)
        assertEquals(1, fileMsg.files.size)
        assertEquals("9988", fileMsg.files.first().snapId)
        assertEquals("Movie.mkv", fileMsg.files.first().name)
        assertEquals(1048576L, fileMsg.files.first().size)

        // 115 chat_history/ls 实际使用 body 字段 + send_time
        val bodyMsgObj = json.parseToJsonElement(
            """{"mid":"103","from_id":"2000","send_time":"1700000500","body":"{\"b\":\"  你好老乡  \"}"}""",
        ) as JsonObject
        val bodyMsg = Pan115ChatParsers.parseMessage(bodyMsgObj, "2000", "1000")!!
        assertEquals(Pan115ChatMsgType.TEXT, bodyMsg.type)
        assertEquals("你好老乡", bodyMsg.text)
        assertTrue(bodyMsg.sendTimeMs > 1_699_000_000_000L)

        // contact/ls 使用 send_time 而非 t（t 为 user_type）
        val convWithUserType = json.parseToJsonElement(
            """{"c_id":"123","c_n":"客服","t":1,"send_time":1700000600,"b":"{\"b\":\"欢迎\"}"}""",
        ) as JsonObject
        val conv2 = Pan115ChatParsers.parseConversation(convWithUserType)!!
        assertTrue(conv2.lastMessageTimeMs > 1_699_000_000_000L)
        assertEquals("欢迎", conv2.lastMessagePreview)
    }

    @Test
    fun parsesNoticeChannelAndSystemNotice() {
        val chObj = json.parseToJsonElement(
            """{"id":"sys_notice","title":"系统通知","desc":"您有新的通知","unread":2}""",
        ) as JsonObject
        val ch = Pan115ChatParsers.parseNoticeChannel(chObj)!!
        assertEquals("sys_notice", ch.id)
        assertEquals(2, ch.unreadCount)

        val itemObj = json.parseToJsonElement(
            """{"nid":"5001","title":"空间变动","content":"您的会员已续期","create_time":"1700000400","is_read":0}""",
        ) as JsonObject
        val item = Pan115ChatParsers.parseNoticeItem(itemObj, "系统通知")!!
        assertEquals("5001", item.id)
        assertEquals("您的会员已续期", item.content)
        assertFalse(item.isRead)
    }

    @Test
    fun buildsAndParsesSearchHistoryMatchingWebContract() {
        val q1 = Pan115ChatBackend.buildSearchHistoryQuery("T9876", "  4K  ", limit = 25)
        assertEquals("T9876", q1["contact_id"])
        assertEquals("4K", q1["key"])
        assertFalse(q1.containsKey("keyword"))
        assertEquals("25", q1["limit"])
        assertEquals("0", q1["order"])
        assertFalse(q1.containsKey("cursor"))

        val q2 = Pan115ChatBackend.buildSearchHistoryQuery("T9876", "4K", cursor = "cur_2")
        assertEquals("cur_2", q2["cursor"])

        val resp = json.parseToJsonElement(
            """{"state":true,"data":{"list":[{"mid":"201","from_id":"1000","send_time":"1700001000","body":"{\"b\":\"找到4K资源\"}"}],"next_cursor":"next_abc","has_more":true}}""",
        ) as JsonObject
        val page = Pan115ChatBackend.parseSearchHistoryResponse(resp, "T9876", "1000")
        assertEquals(1, page.messages.size)
        assertEquals("201", page.messages.first().mid)
        assertEquals("找到4K资源", page.messages.first().text)
        assertTrue(page.messages.first().isSelf)
        assertEquals("next_abc", page.nextCursor)
        assertTrue(page.hasMore)

        val noCursorResp = json.parseToJsonElement(
            """{"state":true,"data":{"list":[],"left":1}}""",
        ) as JsonObject
        val emptyPage = Pan115ChatBackend.parseSearchHistoryResponse(noCursorResp, "T9876", "1000")
        assertTrue(emptyPage.messages.isEmpty())
        assertFalse(emptyPage.hasMore)
    }

    @Test
    fun buildsSendFilesPayloadForFoldersAndMultipleFiles() {
        val folder = PanFile(
            id = "cid_10",
            name = "4K 剧集",
            isFolder = true,
            size = 999L,
            downloadSize = 0L,
            modifiedAt = 1_700_000_000_000L,
            createdAt = 1_700_000_000_000L,
            isSystem = false,
            parentId = "0",
            etag = "",
            s3KeyFlag = "pc_folder",
            downloadUrl = "",
            thumbnail = "",
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
        )
        val video = PanFile(
            id = "fid_20",
            name = "demo.mkv",
            isFolder = false,
            size = 2048L,
            downloadSize = 2048L,
            modifiedAt = 1_700_000_100_000L,
            createdAt = 1_700_000_100_000L,
            isSystem = false,
            parentId = "cid_10",
            etag = "SHA1VAL",
            s3KeyFlag = "pc_video",
            downloadUrl = "",
            thumbnail = "",
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
        )
        val doc = PanFile(
            id = "fid_30",
            name = "说明.PDF",
            isFolder = false,
            size = 512L,
            downloadSize = 512L,
            modifiedAt = 1_700_000_200_000L,
            createdAt = 1_700_000_200_000L,
            isSystem = false,
            parentId = "cid_10",
            etag = "  ",
            s3KeyFlag = "pc_doc",
            downloadUrl = "",
            thumbnail = "",
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
        )
        val payload = Pan115ChatBackend.buildSendFilesPayload(
            listOf(folder to "pc_folder_resolved", video to "pc_video", doc to "pc_doc"),
        )
        val root = json.parseToJsonElement(payload) as JsonObject
        val arr = root["file"] as JsonArray
        assertEquals(3, arr.size)

        val fObj = arr[0] as JsonObject
        assertEquals("pc_folder_resolved", fObj["pickcode"]!!.jsonPrimitive.content)
        assertEquals("cid_10", fObj["pid"]!!.jsonPrimitive.content)
        assertEquals("folder", fObj["t"]!!.jsonPrimitive.content)
        assertEquals("4K 剧集", fObj["n"]!!.jsonPrimitive.content)
        assertEquals(1, fObj["folder"]!!.jsonPrimitive.int)
        assertEquals(0L, fObj["s"]!!.jsonPrimitive.long)
        assertFalse(fObj.containsKey("sha1"))
        assertEquals(-1, fObj["video"]!!.jsonPrimitive.int)

        val vObj = arr[1] as JsonObject
        assertEquals("pc_video", vObj["pickcode"]!!.jsonPrimitive.content)
        assertEquals("cid_10", vObj["pid"]!!.jsonPrimitive.content)
        assertEquals("mkv", vObj["t"]!!.jsonPrimitive.content)
        assertEquals(0, vObj["folder"]!!.jsonPrimitive.int)
        assertEquals(2048L, vObj["s"]!!.jsonPrimitive.long)
        assertEquals(1, vObj["video"]!!.jsonPrimitive.int)
        assertEquals("SHA1VAL", vObj["sha1"]!!.jsonPrimitive.content)

        val dObj = arr[2] as JsonObject
        assertEquals("pc_doc", dObj["pickcode"]!!.jsonPrimitive.content)
        assertEquals("cid_10", dObj["pid"]!!.jsonPrimitive.content)
        assertEquals("pdf", dObj["t"]!!.jsonPrimitive.content)
        assertEquals(0, dObj["folder"]!!.jsonPrimitive.int)
        assertEquals(512L, dObj["s"]!!.jsonPrimitive.long)
        assertFalse(dObj.containsKey("sha1"))
        assertEquals(-1, dObj["video"]!!.jsonPrimitive.int)

        // 验证本地群发记录保存与还原后重新构造文件夹载荷仍不含 sha1 且保持自身 cid
        val roundTripped = Pan115LocalGroupFileItem.fromPanFile(folder).toPanFile()
        val retryPayload = json.parseToJsonElement(
            Pan115ChatBackend.buildSendFilesPayload(listOf(roundTripped to "pc_folder_resolved")),
        ) as JsonObject
        val retryObj = (retryPayload["file"] as JsonArray)[0] as JsonObject
        assertEquals("cid_10", retryObj["pid"]!!.jsonPrimitive.content)
        assertEquals("folder", retryObj["t"]!!.jsonPrimitive.content)
        assertFalse(retryObj.containsKey("sha1"))
        assertEquals(-1, retryObj["video"]!!.jsonPrimitive.int)
    }

    @Test
    fun localGroupStoreSupportsCrudRetryUpdateAndCorruptProtection() {
        var backing: String? = null
        val store = Pan115LocalGroupStore(
            readRaw = { backing },
            writeRaw = { backing = it; true },
        )
        val m1 = Pan115LocalGroupMember("1001", "张三")
        val m2 = Pan115LocalGroupMember("T2002", "资源群", isGroup = true)

        val created = store.saveGroup(existingId = null, name = "影视分享", members = listOf(m1, m2, m1), nowMs = 100L)
        assertEquals(1, created.size)
        assertEquals(2, created.first().members.size)
        val gid = created.first().id

        val r1 = Pan115LocalGroupRecord(
            id = "rec_1",
            text = "ed2k://...",
            timeMs = 200L,
            totalCount = 2,
            successIds = listOf("1001"),
            failed = mapOf("T2002" to "超时"),
        )
        val afterRecord = store.upsertRecord(gid, r1)
        assertEquals(1, afterRecord.first().records.size)
        assertEquals("ed2k://...", afterRecord.first().lastPreview)

        val r1Retried = r1.copy(timeMs = 300L, successIds = listOf("1001", "T2002"), failed = emptyMap())
        val afterRetry = store.upsertRecord(gid, r1Retried)
        assertEquals(1, afterRetry.first().records.size)
        assertTrue(afterRetry.first().records.first().failed.isEmpty())

        // 模拟重启重新读取
        val reloaded = Pan115LocalGroupStore(readRaw = { backing }, writeRaw = { backing = it; true }).load()
        assertEquals(1, reloaded.size)
        assertEquals("影视分享", reloaded.first().name)
        assertEquals(2, reloaded.first().records.first().successIds.size)

        val afterDelete = store.deleteGroup(gid)
        assertTrue(afterDelete.isEmpty())

        // 损坏 JSON 不得覆盖原始数据
        var writes = 0
        val corruptRaw = "{not-valid-json"
        val corruptStore = Pan115LocalGroupStore(readRaw = { corruptRaw }, writeRaw = { writes++; true })
        assertTrue(corruptStore.load().isEmpty())
        assertTrue(corruptStore.storageError.isNotBlank())
        corruptStore.saveGroup(null, "新组", listOf(m1))
        assertEquals(0, writes)
    }
}
