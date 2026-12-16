package com.cloud123.app.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.MediaType
import okio.Buffer
import okio.BufferedSource
import okio.Timeout
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class CancellableHttpTest {
    private class FakeCall(private val blocking: Boolean = false) : Call {
        val started = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        @Volatile var closed = false
        @Volatile var executed = false
        private val request = Request.Builder().url("https://example.invalid/").build()
        override fun request() = request
        override fun execute(): Response {
            executed = true; started.countDown()
            if (blocking) {
                check(cancelled.await(5, TimeUnit.SECONDS)) { "call was not cancelled" }
                throw IOException("cancelled")
            }
            val body = object : ResponseBody() {
                val content = Buffer().writeUtf8("body")
                override fun contentType(): MediaType? = null
                override fun contentLength(): Long = 4
                override fun source(): BufferedSource = content
                override fun close() { closed = true; super.close() }
            }
            return Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(body).build()
        }
        override fun enqueue(responseCallback: Callback) { error("not used") }
        override fun cancel() { cancelled.countDown() }
        override fun isExecuted() = executed
        override fun isCanceled() = cancelled.count == 0L
        override fun timeout() = Timeout()
        override fun clone(): Call = FakeCall(blocking)
    }
    @Test fun closesBodyOnSuccess() = runBlocking {
        val call = FakeCall()
        assertEquals("body", CancellableHttp.use(call) { response, _ -> response.body!!.string() })
        assertTrue(call.closed)
    }
    @Test fun closesBodyWhenConsumerFails() = runBlocking {
        val call = FakeCall()
        try { CancellableHttp.use(call) { _, _ -> error("consumer failure") }; fail("must fail") }
        catch (error: IllegalStateException) { assertEquals("consumer failure", error.message) }
        assertTrue(call.closed)
    }
    @Test fun coroutineCancellationCancelsBlockingExecute() = runBlocking {
        val call = FakeCall(true)
        val task = async(Dispatchers.IO) { CancellableHttp.use(call) { _, _ -> Unit } }
        withTimeout(3000) { while (call.started.count > 0) delay(5); task.cancelAndJoin() }
        assertTrue(call.isCanceled())
    }
}
