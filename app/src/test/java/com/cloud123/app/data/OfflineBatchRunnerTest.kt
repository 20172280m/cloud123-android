package com.cloud123.app.data

import com.cloud123.app.core.ApiException
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class OfflineBatchRunnerTest {
    private fun resolved(url: String) = OfflineApi.Resolved(url, "resource", 1, listOf("12"))
    private fun scope() = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    @Test fun folderChoiceIsSharedByTheWholeBatch() = runBlocking {
        val scope = scope()
        val submissions = mutableListOf<String>()
        val runner = OfflineBatchRunner(::resolved, { _, _ -> fail("must honor selected directory") },
            scope, { yield() }, submitToFolder = { _, ids, parent ->
                assertEquals(listOf("12"), ids)
                submissions += parent
            })
        try {
            runner.setText("https://host/one\nhttps://host/two")
            runner.start(targetParentId = "12345")
            withTimeout(2000) { while (runner.state.value.running) yield() }
            assertEquals(listOf("12345", "12345"), submissions)
        } finally { scope.cancel() }
    }
    @Test fun continuesAfterStopWithoutRepeatingCompletedItems() = runBlocking {
        val scope = scope(); val submissions = mutableListOf<String>()
        lateinit var runner: OfflineBatchRunner
        runner = OfflineBatchRunner(::resolved, { id, _ ->
            submissions += id
            if (submissions.size == 1) runner.stop()
        }, scope, { yield() })
        try {
            runner.setText("https://host/one\nhttps://host/two")
            runner.start()
            withTimeout(2000) { while (runner.state.value.running) yield() }
            assertEquals(listOf("https://host/one"), submissions)
            assertEquals(OfflineBatchRunner.Phase.WAITING, runner.state.value.items[1].phase)
            runner.start()
            withTimeout(2000) { while (runner.state.value.running) yield() }
            assertEquals(listOf("https://host/one", "https://host/two"), submissions)
        } finally { scope.cancel() }
    }
    @Test fun unknownSubmissionNeverAutoRetriesOrEntersRetryFailed() = runBlocking {
        val scope = scope(); var count = 0
        val runner = OfflineBatchRunner(::resolved, { _, _ -> count++; throw OfflineSubmitPending() }, scope, { yield() })
        try {
            runner.setText("https://host/one"); runner.start()
            withTimeout(2000) { while (runner.state.value.running) yield() }
            assertEquals(OfflineBatchRunner.Phase.UNKNOWN, runner.state.value.items.single().phase)
            runner.start(retryFailed = true)
            assertEquals(1, count)
        } finally { scope.cancel() }
    }
    @Test fun explicitUnknownFenceCanOnlyBeClearedAfterUserConfirmation() = runBlocking {
        val testScope = scope()
        val pending = mutableSetOf<String>()
        var submits = 0
        val runner = OfflineBatchRunner(
            resolve = ::resolved,
            submit = { id, _ ->
                submits++
                pending += id
                throw OfflineSubmitPending()
            },
            scope = testScope,
            pause = { yield() },
            clearPending = { pending.remove(it) },
        )
        try {
            runner.setText("https://host/one")
            runner.start()
            withTimeout(2000) { while (runner.state.value.running) yield() }
            assertEquals(OfflineBatchRunner.Phase.UNKNOWN, runner.state.value.items.single().phase)
            assertEquals("https://host/one", runner.state.value.items.single().resourceId)
            assertTrue(runner.clearUnknown("https://host/one"))
            assertEquals(OfflineBatchRunner.Phase.WAITING, runner.state.value.items.single().phase)
            runner.start()
            withTimeout(2000) { while (runner.state.value.running) yield() }
            assertEquals(2, submits)
            assertEquals(OfflineBatchRunner.Phase.UNKNOWN, runner.state.value.items.single().phase)
        } finally { testScope.cancel() }
    }

    @Test fun retriesResolveButDoesNotResubmitConfirmedSuccess() = runBlocking {
        val scope = scope(); var resolves = 0; var submits = 0
        val runner = OfflineBatchRunner({ url -> resolves++; if (resolves < 3) throw ApiException("busy"); resolved(url) }, { _, _ -> submits++ }, scope, { yield() })
        try {
            runner.setText("https://host/one"); runner.start()
            withTimeout(2000) { while (runner.state.value.running) yield() }
            assertEquals(3, resolves); assertEquals(1, submits)
            assertEquals(OfflineBatchRunner.Phase.OK, runner.state.value.items.single().phase)
            runner.start(); assertEquals(1, submits)
        } finally { scope.cancel() }
    }
    @Test fun cancellationAfterSubmitMarksResultUnknown() = runBlocking {
        val scope = scope()
        val entered = CompletableDeferred<Unit>()
        val runner = OfflineBatchRunner(::resolved, { _, _ ->
            entered.complete(Unit)
            awaitCancellation()
        }, scope, { yield() })
        try {
            runner.setText("https://host/one")
            runner.start()
            entered.await()
            scope.cancel()
            scope.coroutineContext[kotlinx.coroutines.Job]!!.join()
            assertFalse(runner.state.value.running)
            assertEquals(OfflineBatchRunner.Phase.UNKNOWN, runner.state.value.items.single().phase)
        } finally { scope.cancel() }
    }

    @Test fun resetCancelsBlockedResolveAndClearsInput() = runBlocking {
        val scope = scope()
        val runner = OfflineBatchRunner({ awaitCancellation() }, { _, _ -> fail("must not submit") }, scope, { yield() })
        try {
            runner.setText("https://host/one"); runner.start()
            runner.resetSession()
            assertFalse(runner.state.value.running)
            assertTrue(runner.state.value.items.isEmpty())
            assertEquals("", runner.state.value.text)
        } finally { scope.cancel() }
    }
    @Test fun unexpectedSubmitIoIsUnknownAndManualFailedRetryDoesNotResend() = runBlocking {
        val scope = scope(); var submits = 0
        val runner = OfflineBatchRunner(::resolved, { _, _ -> submits++; throw java.io.IOException("reply lost") }, scope, { yield() })
        try {
            runner.setText("https://host/one"); runner.start()
            withTimeout(2000) { while (runner.state.value.running) yield() }
            assertEquals(OfflineBatchRunner.Phase.UNKNOWN, runner.state.value.items.single().phase)
            runner.start(retryFailed=true)
            assertEquals(1, submits)
        } finally { scope.cancel() }
    }

    @Test fun acceptExternalLinksMergesPendingAndReplacesFinishedBatch() = runBlocking {
        val scope = scope()
        val runner = OfflineBatchRunner(::resolved, { _, _ -> }, scope, { yield() })
        try {
            assertTrue(runner.acceptExternalLinks(listOf("magnet:?xt=urn:btih:aaa")))
            assertEquals("magnet:?xt=urn:btih:aaa", runner.state.value.text)

            assertTrue(runner.acceptExternalLinks(listOf("magnet:?xt=urn:btih:aaa", "magnet:?xt=urn:btih:bbb")))
            assertEquals("magnet:?xt=urn:btih:aaa\nmagnet:?xt=urn:btih:bbb", runner.state.value.text)

            runner.start()
            withTimeout(2000) { while (runner.state.value.running) yield() }
            assertEquals(2, runner.state.value.items.size)

            assertTrue(runner.acceptExternalLinks(listOf("magnet:?xt=urn:btih:ccc")))
            assertEquals("magnet:?xt=urn:btih:ccc", runner.state.value.text)
            assertTrue(runner.state.value.items.isEmpty())
            assertFalse(runner.acceptExternalLinks(listOf("https://user:pass@host/bad", "magnet:?")))
        } finally { scope.cancel() }
    }

}
