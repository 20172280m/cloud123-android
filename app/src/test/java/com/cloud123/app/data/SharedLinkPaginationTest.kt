package com.cloud123.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class SharedLinkPaginationTest {
    private fun file(id: String) = SharedLinkFile(id, "file$id", false, 1, "")
    @Test fun rejectsMissingListAndFullPageWithoutCursor() {
        val missingList = Json.parseToJsonElement("{\"Next\":\"-1\"}").jsonObject
        try {
            parseSharedLinkPage(missingList, page = 1, limit = 1)
            fail("missing InfoList must not become an empty directory")
        } catch (_: com.cloud123.app.core.ApiException) { }

        val fullPage = Json.parseToJsonElement(
            """{"InfoList":[{"FileId":"1","FileName":"one","Type":0,"Size":1}]}""",
        ).jsonObject
        try {
            parseSharedLinkPage(fullPage, page = 1, limit = 1)
            fail("full page without cursor must not claim completion")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun malformedRowsAreNotSilentlyDropped() {
        val data = Json.parseToJsonElement(
            """{"InfoList":[{"FileName":"missing-id","Type":0,"Size":1}],"Next":"-1"}""",
        ).jsonObject
        try {
            parseSharedLinkPage(data, page = 1)
            fail("malformed share row must fail closed")
        } catch (_: IllegalArgumentException) { }
    }

    @Test fun sharedSaveTimeoutMustKeepTheDuplicateSubmitFence() {
        assertTrue(sharedSaveRequestOutcomeUnknown(com.cloud123.app.core.ApiException("timeout", 408)))
        assertTrue(sharedSaveRequestOutcomeUnknown(com.cloud123.app.core.ApiException("server error", 500)))
        assertFalse(sharedSaveRequestOutcomeUnknown(com.cloud123.app.core.ApiException("rejected", 400)))
    }

    @Test fun sharedSaveSelectionHasAnOverflowSafeGlobalLimit() {
        assertTrue(sharedSaveSelectionFits(MAX_SHARED_SAVE_ITEMS - 1, 1))
        assertFalse(sharedSaveSelectionFits(MAX_SHARED_SAVE_ITEMS, 1))
        assertFalse(sharedSaveSelectionFits(MAX_SHARED_SAVE_ITEMS, Int.MAX_VALUE))
        assertFalse(sharedSaveSelectionFits(-1, 1))
    }

    @Test fun acceptsExplicitEmptyLastPage() {
        val data = Json.parseToJsonElement("""{"InfoList":[],"Next":"-1"}""").jsonObject
        val page = parseSharedLinkPage(data, page = 1, limit = 1)
        assertTrue(page.files.isEmpty())
        assertEquals(0, page.nextPage)
    }

    @Test fun respectsReturnedPageAndIncludesAllFiles() = runBlocking {
        val calls = mutableListOf<Int>()
        val all = SharedLinkApi.collectPages { page ->
            calls += page
            if (page == 1) SharedLinkPage(listOf(file("1")), 7) else SharedLinkPage(listOf(file("2")), 0)
        }
        assertEquals(listOf(1, 7), calls)
        assertEquals(listOf("1", "2"), all.map { it.id })
    }
    @Test fun rejectsPageCyclesAndRepeatedFileIds() = runBlocking {
        try { SharedLinkApi.collectPages { SharedLinkPage(listOf(file("1")), 1) }; fail("cycle") }
        catch (_: IllegalArgumentException) { }
        try { SharedLinkApi.collectPages { SharedLinkPage(listOf(file("1")), it + 1) }; fail("duplicate") }
        catch (_: IllegalArgumentException) { }
    }
    @Test fun cancellationAndPageFailureDoNotReturnPartialSuccess() = runBlocking {
        try {
            SharedLinkApi.collectPages { if (it == 1) SharedLinkPage(listOf(file("1")), 2) else error("offline") }
            fail("must fail")
        } catch (_: IllegalStateException) { }
        try { SharedLinkApi.collectPages { throw CancellationException() }; fail("must cancel") }
        catch (_: CancellationException) { }
    }
    @Test fun emptyPageCannotClaimMore() = runBlocking {
        try { SharedLinkApi.collectPages { SharedLinkPage(emptyList(), 2) }; fail("must reject") }
        catch (_: IllegalArgumentException) { }
    }
}
