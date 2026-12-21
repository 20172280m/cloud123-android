package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class OfflineApiTest {
    private fun json(text: String) = Json.parseToJsonElement(text).jsonObject
    private fun reject(block: () -> Unit) { try { block(); fail("must reject") } catch (_: Exception) { } }
    @Test fun offlineSubmitFenceKeyIsOpaqueAndResourceSpecific() {
        val key = offlineSubmitFenceKey("resource-123")
        assertEquals(key, offlineSubmitFenceKey("resource-123"))
        assertNotEquals("resource-123", key)
        assertNotEquals(key, offlineSubmitFenceKey("resource-456"))
    }

    @Test fun resolvesActualFileIdsAndNeverInventsFileZero() {
        val result = OfflineApi.parseResolved(json("""{"result":0,"id":"resource","files":[{"id":12},{"id":"13"}],"name":"torrent"}"""))
        assertEquals(listOf("12", "13"), result.fileIds)
        reject { OfflineApi.parseResolved(json("""{"result":0,"id":"resource","files":[]}""")) }
        reject { OfflineApi.parseResolved(json("""{"result":0,"id":"resource","files":[{"id":12},{"id":12}]}""")) }
        reject { OfflineApi.parseResolved(json("""{"result":0,"id":"resource","files":[{"id":12},{"id":0}]}""")) }
        reject { OfflineApi.parseResolved(json("""{"result":0,"id":"resource","files":[{"id":12},false]}""")) }
        reject { OfflineApi.parseResolved(json("""{"result":0,"id":"resource","files":[{"id":"bad"}]}""")) }
    }
    @Test fun missingResultDoesNotCountAsSuccessfulResolve() {
        reject { OfflineApi.parseResolved(json("""{"id":"resource","files":[{"id":12}]}""")) }
    }
    @Test fun duplicateErrorKeepsBusinessCodeAndMessage() {
        try { OfflineApi.parseResolved(json("""{"result":1,"err_code":5}""")); fail("must fail") }
        catch (error: ApiException) { assertEquals(5, error.code); assertTrue(OfflineBatchRules.exists(error)) }
    }
    @Test fun emptyReceiptIsUnknownNotSuccess() {
        try { OfflineApi.requireReceipt(json("{}")); fail("must be unknown") }
        catch (_: OfflineSubmitPending) { }
        for (value in listOf("false", "null", "{}", "0.5", "\"bad\"")) {
            try { OfflineApi.requireReceipt(json("{\"result\":$value}")); fail("unknown") }
            catch (_: OfflineSubmitPending) { }
            reject { OfflineApi.parseResolved(json("{\"result\":$value,\"id\":\"r\",\"files\":[{\"id\":12}]}")) }
        }
        OfflineApi.requireReceipt(json("""{"result":0,"task_id":"12"}"""))
        reject { OfflineApi.requireReceipt(json("""{"result":1,"err_code":3,"err_msg":"failed"}""")) }
    }
    @Test fun emptyListAfterDeleteParsesAsEmpty() {
        // 删任务后服务端可能不返 list / list=null / data 空，旧解析报格式无效且不刷新
        for (text in listOf("{}", """{"list":null}""", """{"list":null,"total":0}""", """{"total":"0"}""", """{"list":[]}""")) {
            val (tasks, more) = OfflineApi.parseListPage(json(text), 1, 100)
            assertTrue(tasks.isEmpty()); assertFalse(more)
        }
        assertTrue(OfflineApi.parseListPage(null, 1, 100).first.isEmpty())
        val (tasks, _) = OfflineApi.parseListPage(json("""{"list":[{"task_id":"7","name":"a","status":0}],"total":"1"}"""), 1, 100)
        assertEquals(listOf("7"), tasks.map { it.id })
        reject { OfflineApi.parseListPage(json("""{"total":3}"""), 1, 100) }
        reject { OfflineApi.parseListPage(json("""{"list":[{"task_id":"7"},null]}"""), 1, 100) }
        reject { OfflineApi.parseListPage(json("""{"list":[false]}"""), 1, 100) }
        reject { OfflineApi.parseListPage(json("""{"list":[],"total":5}"""), 1, 100) }
        val (tailEmpty, tailMore) = OfflineApi.parseListPage(json("""{"list":[],"total":5}"""), 2, 100)
        assertTrue(tailEmpty.isEmpty())
        assertFalse(tailMore)
    }
    @Test fun largeTaskListExceedingRequestedPageSizeDoesNotThrow() = runBlocking {
        val itemsJson = (1..150).joinToString(",") { """{"task_id":"$it","name":"task-$it","status":2}""" }
        val (allInOne, moreTotal) = OfflineApi.parseListPage(json("""{"list":[$itemsJson],"total":150}"""), 1, 100)
        assertEquals(150, allInOne.size)
        assertFalse(moreTotal)

        var unpaginatedCalls = 0
        val unpaginatedResult = OfflineApi.collectAllPages(pageSize = 100) { page, size ->
            unpaginatedCalls++
            OfflineApi.parsePageResult(json("""{"list":[$itemsJson]}"""), page, size)
        }
        assertEquals(150, unpaginatedResult.size)
        assertEquals(2, unpaginatedCalls)
    }
    @Test fun collectAllPagesHandlesServerPageCapAndShiftedOverlap() = runBlocking {
        fun batchJson(ids: IntRange, total: Int): String {
            val rows = ids.joinToString(",") { """{"task_id":"$it","name":"t-$it","status":1}""" }
            return """{"list":[$rows],"total":$total}"""
        }
        val calls = mutableListOf<Int>()
        val result = OfflineApi.collectAllPages(pageSize = 100) { page, size ->
            calls += page
            when (page) {
                1 -> OfflineApi.parsePageResult(json(batchJson(1..50, 120)), page, size)
                2 -> OfflineApi.parsePageResult(json(batchJson(50..99, 120)), page, size)
                3 -> OfflineApi.parsePageResult(json(batchJson(100..120, 120)), page, size)
                else -> OfflineApi.parsePageResult(json("""{"list":[],"total":120}"""), page, size)
            }
        }
        assertEquals(listOf(1, 2, 3), calls)
        assertEquals((1..120).map { it.toString() }, result.map { it.id })
    }
    @Test fun linksFilterUnsupportedSchemesAndDeduplicate() {
        val links = OfflineBatchRules.links(
            "https://host/file\nftp://host/file\nhttps://host/file\nmagnet:?xt=urn:btih:abc\n" +
                "magnet:?xt=urn:btih:def&dn=[测试] 电影\nmagnet:\nmagnet:?\nhello\nhttps://user:pass@host/file",
        )
        assertEquals(
            listOf("https://host/file", "magnet:?xt=urn:btih:abc", "magnet:?xt=urn:btih:def&dn=[测试] 电影"),
            links,
        )
        assertTrue(OfflineBatchRules.limited(ApiException("too many requests", 429)))
        assertFalse(OfflineBatchRules.exists(IllegalStateException("offline")))
    }

    @Test fun offlineLinkInboxValidatesAndExtractsMagnetLinks() {
        com.cloud123.app.core.OfflineLinkInbox.consumeAll()
        assertFalse(com.cloud123.app.core.OfflineLinkInbox.offer("https://host/file"))
        assertFalse(com.cloud123.app.core.OfflineLinkInbox.offer("magnet:?"))
        assertTrue(com.cloud123.app.core.OfflineLinkInbox.offer("MAGNET:?xt=urn:btih:123456&dn=[Movie] Name"))
        assertTrue(
            com.cloud123.app.core.OfflineLinkInbox.offerFromText(
                "分享磁力：\nmagnet:?xt=urn:btih:abcdef&dn=Demo，\n以及无效 magnet:",
            ),
        )
        assertTrue(com.cloud123.app.core.OfflineLinkInbox.hasPending())
        assertEquals(
            listOf("MAGNET:?xt=urn:btih:123456&dn=[Movie] Name", "magnet:?xt=urn:btih:abcdef&dn=Demo"),
            com.cloud123.app.core.OfflineLinkInbox.consumeAll(),
        )
        assertFalse(com.cloud123.app.core.OfflineLinkInbox.hasPending())
    }

    @Test fun parsesOptionalFileAndParentIdsDefensively() {
        val (tasks, _) = OfflineApi.parseListPage(
            json(
                """{"list":[
                    {"task_id":"101","name":"movie.mkv","status":2,"size":1024,"file_id":"999","parent_file_id":"88"},
                    {"task_id":"102","name":"zero.mkv","status":2,"file_id":"0","parent_file_id":"0"},
                    {"task_id":"103","name":"camel.mkv","status":0,"fileId":555,"dirId":77}
                ],"total":3}""",
            ),
            1,
            100,
        )
        assertEquals("999", tasks[0].fileId)
        assertEquals("88", tasks[0].parentFileId)
        assertEquals("", tasks[1].fileId)
        assertEquals("0", tasks[1].parentFileId)
        assertEquals("555", tasks[2].fileId)
        assertEquals("77", tasks[2].parentFileId)
    }

    @Test fun parsePageResultKeepsHasMoreTrueWhenServerReturnsFewerRowsThanPageSize() {
        val rows = (51..100).joinToString(",") { """{"task_id":"$it","name":"t-$it","status":2}""" }
        val page2 = OfflineApi.parsePageResult(json("""{"list":[$rows],"total":120}"""), page = 2, pageSize = 100)
        assertEquals(50, page2.tasks.size)
        assertTrue(page2.hasMore)
    }
}
