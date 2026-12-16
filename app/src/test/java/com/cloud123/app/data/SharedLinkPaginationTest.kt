package com.cloud123.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SharedLinkPaginationTest {
    private fun file(id: String) = SharedLinkFile(id, "file$id", false, 1, "")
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
