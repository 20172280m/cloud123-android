package com.cloud123.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class CopyTaskTest {
    private fun json(raw: String) = Json.parseToJsonElement(raw).jsonObject
    private class Fake(var receipt: JsonObject?) : CopyTask.Gateway {
        var submits=0; var polls=0
        var response: JsonObject?=null
        var failure: Exception?=null
        override suspend fun submit(body: JsonObject): JsonObject? { submits++; return receipt }
        override suspend fun status(id: String): JsonObject? { polls++; failure?.let { throw it }; return response }
    }
    @Test fun onlyExplicitSynchronousOrPolledCompletionIsSuccess() = runBlocking {
        val sync=Fake(json("""{"mode":2}"""))
        CopyTask.run(json("{}"),sync) { }
        assertEquals(0,sync.polls)
        val async=Fake(json("""{"mode":1,"taskId":"task"}""")); async.response=json("""{"status":2}""")
        CopyTask.run(json("{}"),async) { }
        assertEquals(1,async.submits); assertEquals(1,async.polls)
    }
    @Test fun missingOrInvalidReceiptsAndStatusesArePendingNotSuccess() = runBlocking {
        for (receipt in listOf(null,json("{}"),json("""{"mode":2.5}"""),json("""{"mode":false}"""))) {
            try { CopyTask.run(json("{}"),Fake(receipt)) { }; fail("must be pending") } catch (_: CopyResultPending) { }
        }
        for (state in listOf("null","false","2.5","{}","\"bad\"")) {
            val api=Fake(json("""{"taskId":"task"}""")); api.response=json("{\"status\":$state}")
            try { CopyTask.run(json("{}"),api) { }; fail("must be pending") }
            catch (error: CopyResultPending) { assertEquals("task",error.taskId) }
            assertEquals(1,api.submits)
        }
    }
    @Test fun lostPollReplyAndTimeoutKeepTaskIdWithoutResubmitting() = runBlocking {
        val api=Fake(json("""{"taskId":"task"}""")); api.failure=java.io.IOException("lost")
        try { CopyTask.run(json("{}"),api) { }; fail("must be pending") }
        catch (error: CopyResultPending) { assertEquals("task",error.taskId) }
        assertEquals(1,api.submits)
        api.failure=null; api.response=json("""{"status":1}""")
        try { CopyTask.run(json("{}"),api) { }; fail("must time out") }
        catch (error: CopyResultPending) { assertEquals("task",error.taskId) }
        assertEquals(31,api.polls)
    }
    @Test fun cancellationStopsPollingImmediately() = runBlocking {
        val api=Fake(json("""{"taskId":"task"}""")); api.failure=CancellationException("stop")
        try { CopyTask.run(json("{}"),api) { }; fail("must cancel") } catch (_: CancellationException) { }
        assertEquals(1,api.polls);assertEquals(1,api.submits)
    }
}
