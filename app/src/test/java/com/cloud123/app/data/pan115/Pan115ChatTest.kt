package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.core.AuthExpiredException
import com.cloud123.app.model.PanFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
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
    fun pendingRequestsExcludeHistoryFriendsAndLocallyAcceptedWhileDeduplicating() {
        fun req(id: String, status: Int, time: Long = 1L) = Pan115FriendRequest(id, id, status = status, timeMs = time)
        val requests = listOf(req("11", 0), req("12", 1), req("13", 2), req("14", 0), req("15", 0),
            req("16", 0), req("16", 1, 5), req("15", 0, 7))
        val pending = pendingFriendRequests(requests, listOf(Pan115Friend("11", "已同意")), setOf("14"))
        assertEquals(listOf(req("15", 0, 7)), pending)
    }

    @Test
    fun sentConversationImmediatelyMovesUnderPinnedAndKeepsMetadata() {
        val pinned = Pan115Conversation("1", "置顶", isPinned = true)
        val old = Pan115Conversation("2", "备注", unreadCount = 3, isMuted = true, lastMessageTimeMs = 20)
        val recent = Pan115Conversation("3", "上个", lastMessageTimeMs = 30)
        val updated = listOf(pinned, recent, old).afterSend(old.copy(name = "昵称"), "新消息", 100)
        assertEquals(listOf("1", "2", "3"), updated.map { it.contactId })
        assertEquals(old.copy(unreadCount = 0, lastMessagePreview = "新消息", lastMessageTimeMs = 100L), updated[1])
        val added = updated.afterSend(Pan115Conversation("4", "首次会话"), "[文件] 报告", 110)
        assertEquals(listOf("1", "4", "2", "3"), added.map { it.contactId })
    }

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

    @Test fun forwardingUsesTheOriginalMessageOnceWithoutSavingToDrive() {
        val msg = Pan115ChatMessage("93", "11", "11", type = Pan115ChatMsgType.FILE,
            files = listOf(Pan115ChatFile(name = "notice"), Pan115ChatFile(name = "notes")))
        assertEquals(mapOf("contact_id" to "12", "from" to "0", "from_contact" to "11", "mids" to "93",
            "session_id" to "789"), forwardForm(msg, "12", "10", 789).toMap())
        for (id in listOf("10", "11", "T123", "12,14")) assertTrue(runCatching { forwardForm(msg, id, "10", 789) }.isFailure)
        for (invalid in listOf(msg.copy(recalled = true), msg.copy(mid = "93,94"), msg.copy(files = emptyList()))) {
            assertTrue(runCatching { forwardForm(invalid, "12", "10", 789) }.isFailure)
        }
    }

    @Test fun forwardingChecksPerRecipientStatusEvenOnHttpSuccess() {
        fun result(row: String) = json.parseToJsonElement(
            """{"state":true,"data":{"contacts_map":{"12":[$row]}}}""",
        ) as JsonObject
        requireForwarded(result("""{"state":1}"""), "12")
        val denied = json.parseToJsonElement("""{"data":{"deny":1,"contacts_map":{"12":[{"state":1}]}}}""") as JsonObject
        assertTrue(runCatching { requireForwarded(denied, "12") }.isFailure)
        for (row in listOf("""{"state":0}""", """{"state":true,"code":5}""", """{"deny":true}""", "")) {
            assertTrue(runCatching { requireForwarded(result(row), "12") }.isFailure)
        }
        assertTrue(runCatching { requireForwarded(result("""{"state":true}"""), "13") }.isFailure)
    }

    @Test fun resolvesFriendAndRequestAgainstCurrentUser() {
        val item = json.parseToJsonElement("""{"uid":"10","fid":"12","name":"朋友"}""") as JsonObject
        assertEquals("12", Pan115ChatParsers.parseFriend(item, "10")?.uid)
        assertEquals("10", Pan115ChatParsers.parseFriendRequest(item, "12")?.uid)
        assertTrue(Pan115ChatParsers.parseFriendRequest(item, "10")?.uid == "12")
    }

    @Test fun collectsMoreThanOnePageOfFriendsAndStopsOnRepeatedPage() = runBlocking {
        val calls = mutableListOf<Int>()
        val friends = collectFriends(2) { page, _ ->
            calls += page
            (if (page == 0) listOf("11", "12") else listOf("12", "13")).map { Pan115Friend(it, it) }
        }
        assertEquals(listOf(0, 1, 2), calls)
        assertEquals(listOf("11", "12", "13"), friends.map { it.uid })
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

    @Test fun officialSmileyCatalogRoundTripsWithFallbackAndNoArbitraryMarkup() {
        assertEquals(37, default115Faces.size)
        assertEquals("[文档]你看{/:大笑}", encode115Faces("[文档]你看[大笑]"))
        for ((name, url) in default115Faces) {
            assertTrue(url.startsWith("https://yun.115.com/0/face/"))
            assertEquals(url, chatSmiley(JsonObject(emptyMap()), encode115Faces("[$name]"))!!.url)
        }
    }

    @Test fun pickerSelectionAcrossFoldersOnlyTogglesTheRowsInThisResult() {
        fun file(id: String) = Pan115Mappers.toPanFile(json.parseToJsonElement("""{"fid":"$id","n":"$id"}""") as JsonObject)!!
        val first = file("1")
        val second = file("2")
        val third = file("3")
        val original = mapOf("1" to first, "2" to second)
        val add = com.cloud123.app.ui.pan115.togglePickerSelection(original, listOf(second, third, third))
        assertEquals(listOf(first, second, third), add.values.toList())
        val remove = com.cloud123.app.ui.pan115.togglePickerSelection(add, listOf(second, third))
        assertEquals(mapOf("1" to first), remove)
    }

    @Test fun chatNoticeThreadsKeepSeparateRepliesAndRichText() {
        fun notice(pid: Int) = Pan115ChatParsers.parseNoticeItem(json.parseToJsonElement(
            """{"tid":"75","pid":$pid,"create_time":"1700000000","time":"昨天","title":"动态回复",
                "elements":[{"type":1,"data":"消息"},{"data":{"text":"详情"}},{"data":"https://img.example/a.png"}]}"""
        ) as JsonObject, "我聊通知")!!
        assertTrue(notice(1).id != notice(2).id)
        assertEquals("消息 详情", notice(1).content)
        assertEquals(1700000000000L, notice(1).timeMs)
    }

    @Test fun officialNoticeFieldsAndChannelAreNotDiscarded() {
        fun obj(raw: String) = json.parseToJsonElement(raw) as JsonObject
        val channels = chatRows(obj("""{"data":{"list":[{"contact_id":"N52","unread":3}]}}"""))
        val ch = Pan115ChatParsers.parseNoticeChannel(channels.single())!!
        assertEquals("系统通知", ch.title)
        assertEquals(3, ch.unreadCount)
        val rows = chatRows(obj("""{"state":true,"data":[{"notice_id":"881","subject":"续费提醒","body":"会员即将到期","send_time":1700000012}]}"""))
        val item = Pan115ChatParsers.parseNoticeItem(rows.single(), "系统通知")!!
        assertEquals("881", item.id)
        assertEquals("续费提醒", item.title)
        assertEquals("会员即将到期", item.content)
        assertEquals(1700000012000L, item.timeMs)
        assertEquals(rows, chatRows(obj("""{"result":{"data":{"rows":$rows}}}""")))
        assertTrue(chatRows(obj("""{"list":[],"meta":[{"id":"wrong"}]}""")).isEmpty())
        assertTrue(runCatching { noticeRows(obj("""{"state":false,"data":[]}""")) }.isFailure)
        assertTrue(runCatching { noticeRows(obj("""{"error":"bad"}""")) }.isFailure)
        assertEquals("https://msg.115.com/", com.cloud123.app.core.Pan115Config.API_CHAT_SYSTEM_NOTICES)
    }

    @Test fun parses115SmileyAndInlineCodesAndPreservesUnknownLabels() {
        fun msg(body: String) = Pan115ChatParsers.parseMessage(json.parseToJsonElement(
            """{"mid":"811","sender_id":"22","message":$body}"""
        ) as JsonObject, "22", "11")!!
        assertEquals(Pan115ChatMsgType.EMOJI, msg("""{"b":"{/:开心}"}""").type)
        assertEquals("你好😄[新表情]", msg("""{"b":"你好{/01:开心}{/02:新表情}"}""").text)
        val sticker = msg("""{"smiley":{"url":"//img.115.com/s.gif","name":"招手"}}""")
        assertEquals(Pan115ChatMsgType.EMOJI, sticker.type)
        assertEquals("https://img.115.com/s.gif", sticker.emojiUrl)
        assertEquals("", msg("""{"smiley":{"url":"file:///private","id":45}}""").emojiUrl)
        assertEquals("https://img.115.com/x.png", msg("""{"package":[{"url_host":"https://img.115.com","url_medium":"/x.png"}]}""").imageUrl)
        val received = msg("""{"files_115":[{"n":"资料.zip","snap_id":8}]}""")
        assertTrue("from_contact" to "22" in forwardForm(received, "33", "11", 101))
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

    @Test
    fun localGroupIntervalDefaultsToFiveSecondsAndPersistsUpdates() {
        var backing: String? = null
        val store = Pan115LocalGroupStore(
            readRaw = { backing },
            writeRaw = { backing = it; true },
        )
        val created = store.saveGroup(
            existingId = null,
            name = "剧集组",
            members = listOf(Pan115LocalGroupMember("u1", "老乡1")),
            nowMs = 100L,
        )
        assertEquals(5, created.first().safeIntervalSeconds)
        val gid = created.first().id

        val updated = store.updateInterval(gid, 10)
        assertEquals(10, updated.first().safeIntervalSeconds)

        // 旧版 JSON 缺少 intervalSeconds 时默认回落 5 秒
        val legacyJson = """[{"id":"g1","name":"旧组","members":[{"contactId":"u1","name":"A"}],"updatedAtMs":100}]"""
        val legacyLoaded = Pan115LocalGroupStore(readRaw = { legacyJson }, writeRaw = { true }).load()
        assertEquals(5, legacyLoaded.first().safeIntervalSeconds)
    }

    @Test
    fun broadcastThrottleJitterBoundsRiskDetectionPreResolveAndCircuitBreaker() = runBlocking {
        // 1. 间隔抖动范围验证（默认 5 秒 → 5000..7000ms）
        assertEquals(5_000L, Pan115BroadcastThrottle.computeMemberDelayMs(5, 0.0))
        assertEquals(7_000L, Pan115BroadcastThrottle.computeMemberDelayMs(5, 1.0))
        assertEquals(2_000L, Pan115BroadcastThrottle.computeMemberDelayMs(2, 0.0))
        assertEquals(3_000L, Pan115BroadcastThrottle.computeMemberDelayMs(2, 1.0))
        assertEquals(10_000L, Pan115BroadcastThrottle.computeMemberDelayMs(10, 0.0))
        assertEquals(12_500L, Pan115BroadcastThrottle.computeMemberDelayMs(10, 1.0))
        assertEquals("5~7秒", Pan115BroadcastThrottle.formatIntervalRange(5))
        assertEquals("2~3秒", Pan115BroadcastThrottle.formatIntervalRange(2))

        // 2. 风控错误识别
        assertTrue(Pan115BroadcastThrottle.isRiskControlError(AuthExpiredException("115 登录已失效")))
        assertTrue(Pan115BroadcastThrottle.isRiskControlError(ApiException("操作过于频繁，请稍后再试")))
        assertTrue(Pan115BroadcastThrottle.isRiskControlError(ApiException("115 请求被拒绝（HTTP 403）")))
        assertFalse(Pan115BroadcastThrottle.isRiskControlError(ApiException("参数错误: file.0.sha1")))

        val members = (1..6).map { Pan115LocalGroupMember("u$it", "成员$it") }
        val file = PanFile(
            id = "cid_1",
            name = "Season 01",
            isFolder = true,
            size = 0L,
            downloadSize = 0L,
            modifiedAt = 0L,
            createdAt = 0L,
            isSystem = false,
            parentId = "0",
            etag = "",
            s3KeyFlag = "",
            downloadUrl = "",
            thumbnail = "",
            directLink = 0,
            liveSize = 0L,
            liveLink = "",
        )

        // 3. 群发文件只预解析一次 pickCode，并在成员间触发倒计时进度
        var resolveCalls = 0
        val sentIds = mutableListOf<String>()
        val progressLogs = mutableListOf<String>()
        val okOutcome = Pan115BroadcastThrottle.execute(
            targets = members,
            baseSuccessIds = emptySet(),
            preservedFailures = emptyMap(),
            intervalSeconds = 5,
            files = listOf(file),
            resolveFiles = { list ->
                resolveCalls++
                list.map { it.copy(s3KeyFlag = "pc_resolved_once") to "pc_resolved_once" }
            },
            sendOne = { member, resolved ->
                assertEquals("pc_resolved_once", resolved!!.first().second)
                sentIds += member.contactId
            },
            onProgress = { text, _ -> progressLogs += text },
            delayProvider = { 5_000L },
            delayStepMs = 1_000L,
            sleep = { },
        )
        assertEquals(1, resolveCalls)
        assertEquals(6, sentIds.size)
        assertEquals(6, okOutcome.successIds.size)
        assertTrue(okOutcome.failed.isEmpty())
        assertFalse(okOutcome.abortedByRiskControl)
        assertEquals("pc_resolved_once", okOutcome.resolvedFiles!!.first().pickCode)
        assertTrue(progressLogs.any { it.contains("等待 5.0s 后发给 成员2") })

        // 4. 触发风控后立即熔断，停止发送剩余成员并标记风控中止原因
        val riskSentIds = mutableListOf<String>()
        val riskOutcome = Pan115BroadcastThrottle.execute(
            targets = members,
            baseSuccessIds = emptySet(),
            preservedFailures = emptyMap(),
            intervalSeconds = 5,
            sendOne = { member, _ ->
                riskSentIds += member.contactId
                if (member.contactId == "u2") {
                    throw ApiException("发送过于频繁，请稍后再试")
                }
            },
            delayProvider = { 5_000L },
            delayStepMs = 5_000L,
            sleep = { },
        )
        assertEquals(listOf("u1", "u2"), riskSentIds)
        assertTrue(riskOutcome.abortedByRiskControl)
        assertEquals(listOf("u1"), riskOutcome.successIds)
        assertEquals(5, riskOutcome.failed.size)
        assertEquals("发送过于频繁，请稍后再试", riskOutcome.failed["u2"])
        assertEquals(Pan115BroadcastThrottle.RISK_ABORTED_NOTE, riskOutcome.failed["u3"])
        assertEquals(Pan115BroadcastThrottle.RISK_ABORTED_NOTE, riskOutcome.failed["u6"])

        // 5. 倒计时中途取消时，snapshot 必须保留已成功成员并仅把剩余成员标为已取消
        var snapSuccess = emptySet<String>()
        var snapFailed = emptyMap<String, String>()
        val cancelThrown = runCatching {
            Pan115BroadcastThrottle.execute(
                targets = members.take(3),
                baseSuccessIds = emptySet(),
                preservedFailures = emptyMap(),
                intervalSeconds = 5,
                sendOne = { _, _ -> },
                onSnapshot = { s, f, _ -> snapSuccess = s; snapFailed = f },
                delayProvider = { 5_000L },
                delayStepMs = 5_000L,
                sleep = { throw CancellationException("user cancelled") },
            )
        }.exceptionOrNull()
        assertTrue(cancelThrown is CancellationException)
        assertEquals(setOf("u1"), snapSuccess)
        assertEquals(mapOf("u2" to "已取消", "u3" to "已取消"), snapFailed)
    }
}
