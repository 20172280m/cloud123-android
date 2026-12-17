package com.cloud123.app.data

import com.cloud123.app.core.ApiException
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
    }
    @Test fun linksFilterUnsupportedSchemesAndDeduplicate() {
        val links = OfflineBatchRules.links("https://host/file\nftp://host/file\nhttps://host/file\nmagnet:?xt=urn:btih:abc\nhello\nhttps://user:pass@host/file")
        assertEquals(listOf("https://host/file", "magnet:?xt=urn:btih:abc"), links)
        assertTrue(OfflineBatchRules.limited(ApiException("too many requests", 429)))
        assertFalse(OfflineBatchRules.exists(IllegalStateException("offline")))
    }
}
