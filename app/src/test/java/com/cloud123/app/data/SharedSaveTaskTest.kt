package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedSaveTaskTest {
    private fun data(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun preservesTaskIdAndOnlyPollsTheGetEndpoint() = runBlocking {
        val id = sharedSaveTaskId(data("""{"taskID":9876543210123456789}"""))
        assertEquals("9876543210123456789", id)
        assertEquals("abc", sharedSaveTaskId(data("""{"taskID":"","task_id":"abc"}""")))
        assertEquals("001", sharedSaveTaskId(data("""{"taskId":"001"}""")))
        var calls = 0
        pollSharedSave(id, intervalMs = 0) { path, query ->
            assertEquals("/restful/goapi/v1/file/copy/save/get", path)
            assertEquals(mapOf("taskID" to id), query)
            when (++calls) {
                1 -> data("""{"status":0}""")
                2 -> data("""{"status":"1"}""")
                else -> data("""{"status":2,"errorCode":0}""")
            }
        }
        assertEquals(3, calls)
    }

    @Test fun synchronousAndLegacyResultsRemainSupported() = runBlocking {
        val id = sharedSaveTaskId(data("""{"mode":4}"""))
        pollSharedSave(id) { _, _ -> error("同步转存不应查询") }
        pollSharedSave("id") { _, _ -> data("""{"Status":"4"}""") }
        pollSharedSave("id") { _, _ -> data("""{"task_status":"2","error_code":"0"}""") }
        for (result in listOf("""{"status":6}""", """{"status":2,"errorCode":9}""", """{"status":4,"reason":"失败"}""")) {
            val error = runCatching { pollSharedSave("id") { _, _ -> data(result) } }.exceptionOrNull()
            assertTrue(error is ApiException)
        }
    }

    @Test fun unknownOrMismatchedResponsesKeepTheReservationAndDoNotSpin() = runBlocking {
        for (result in listOf("{}", """{"status":99}""", """{"status":2,"taskID":"other"}""", """{"status":4,"taskID":0}""")) {
            var calls = 0
            val error = runCatching {
                pollSharedSave("id", intervalMs = 0) { _, _ -> calls++; data(result) }
            }.exceptionOrNull()
            assertTrue(error is SaveResultPending)
            assertEquals(1, calls)
        }
        assertTrue(runCatching { sharedSaveTaskId(data("""{"taskId":0}""")) }.exceptionOrNull() is SaveResultPending)
        assertTrue(runCatching { pollSharedSave("id") { _, _ -> throw ApiException("offline") } }
            .exceptionOrNull() is SaveResultPending)
        assertTrue(runCatching { pollSharedSave("id", timeoutMs = 50) { _, _ -> awaitCancellation() } }
            .exceptionOrNull() is SaveResultPending)
        assertTrue(runCatching { pollSharedSave("id") { _, _ -> throw CancellationException() } }
            .exceptionOrNull() is CancellationException)
    }

    @Test fun readTimeoutIsRetryableAndParentCancellationStillPropagates() = runBlocking {
        val timeout = runCatching { sharedQuery<Unit>(timeoutMs = 50) { awaitCancellation() } }.exceptionOrNull()
        assertTrue(timeout is ShareQueryTimeout)
        val cancel = runCatching { sharedQuery<Unit> { throw CancellationException() } }.exceptionOrNull()
        assertTrue(cancel is CancellationException)
        assertEquals("ok", sharedQuery { "ok" })
    }

    @Test fun unfinishedOrInconsistentResultsNeverReportSuccess() = runBlocking {
        var calls = 0
        val timeout = runCatching {
            pollSharedSave("task", intervalMs = 0) { _, _ ->
                calls++
                data("""{"status":2,"finished":false}""")
            }
        }.exceptionOrNull()
        assertEquals(30, calls)
        assertTrue(timeout is SaveResultPending && timeout.taskId == "task" && timeout.cause is ShareQueryTimeout)
        val unknown = runCatching {
            pollSharedSave("task") { _, _ -> data("""{"status":"unexpected","finished":true}""") }
        }.exceptionOrNull()
        assertTrue(unknown is SaveResultPending)
    }

    @Test fun directoryPagesPreserveTheirParentAndSkipTreeWalksForMixedSelections() = runBlocking {
        val rows = data("""{"InfoList":[{"FileId":11,"FileName":"dir","Type":1},{"FileId":12,"FileName":"note","Type":0}],"Next":-1}""")
        val siblings = parseSharedLinkPage(rows, 1, parentId = 42L).files
        assertTrue(siblings.all { it.parentId == 42L })
        assertEquals(siblings, normalizeSharedSelection(siblings + siblings.first()) { error("不应展开目录") })
        val child = siblings.last().copy(parentId = 11L)
        val folder = siblings.first()
        assertEquals(listOf(folder), normalizeSharedSelection(listOf(folder, child)) { listOf(child) })
    }

    @Test fun siblingSelectionAndSingleFolderDoNotReadDescendants() = runBlocking {
        val folder = SharedLinkFile("10", "目录", true, 0, "", parentId = 0L)
        val other = folder.copy(id = "20", name = "目录二")
        val items = listOf(folder, other)
        assertEquals(items, normalizeSharedSelection(items) { error("同层无须进入子目录") })
        assertEquals(listOf(folder), normalizeSharedSelection(listOf(folder)) { error("无需展开单个文件夹") })
    }
}
