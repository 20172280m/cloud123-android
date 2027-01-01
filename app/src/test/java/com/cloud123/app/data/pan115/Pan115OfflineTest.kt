package com.cloud123.app.data.pan115

import com.cloud123.app.core.ApiException
import com.cloud123.app.data.OfflineQuota
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class Pan115OfflineTest {
    @Test fun centerRequestsOnePageOf115AndHonorsServerPaging() = runBlocking {
        val calls = mutableListOf<Map<String, String>>()
        val first = read115CenterPage(1) { params ->
            calls += params
            response("""{"state":true,"data":{"page":1,"page_count":2,"count":116,"tasks":[{"info_hash":"first"}]}}""")
        }
        assertEquals(listOf(mapOf("page" to "1", "page_size" to "115")), calls)
        assertTrue(first.hasMore)
        assertEquals(116L, first.total)
        val second = read115CenterPage(2) { params ->
            calls += params
            response("""{"page_count":2,"tasks":[{"info_hash":"last"}]}""")
        }
        assertEquals(mapOf("page" to "2", "page_size" to "115"), calls.last())
        assertFalse(second.hasMore)
        assertEquals("last", second.tasks.single().id)
    }

    @Test fun centerUsesServerPageRowOrCountAndStopsOnShortOrEmptyLastPage() = runBlocking {
        assertTrue(read115CenterPage(1) { response("""{"count":101,"page_row":100,"tasks":[{"info_hash":"a"}]}""") }.hasMore)
        assertFalse(read115CenterPage(2) { response("""{"count":116,"tasks":[{"info_hash":"b"}]}""") }.hasMore)
        assertFalse(read115CenterPage(3) { response("""{"tasks":[]}""") }.hasMore)
        assertFalse(read115CenterPage(1) { response("""{"tasks":[{"info_hash":"a"}]}""") }.hasMore)
        assertTrue(runCatching { read115CenterPage(2) { response("""{"page":1,"tasks":[{"info_hash":"a"}]}""") } }.isFailure)
    }

    private fun response(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun quotaIsIndependentOfTaskCountAndRejectsInvalidData() {
        assertEquals(OfflineQuota(702, 5000), read115Quota(response("""{"state":true,"data":{"used":"702","total":5000}}""")))
        assertEquals(OfflineQuota(0, 5000), read115Quota(response("""{"used":0,"total":5000}""")))
        assertNull(read115Quota(response("""{"count":583,"page_count":6}""")))
        assertNull(read115Quota(response("""{"used":-1,"total":100}""")))
        assertNull(read115Quota(response("""{"state":false,"used":1,"total":100}""")))
    }

    @Test fun quotaEndpointReturnsRemainingInsteadOfUsed() {
        assertEquals(OfflineQuota(702, 5000), read115Quota(response("""{"state":true,"quota":"4298","total":5000}""")))
        assertEquals(OfflineQuota(5, 5), read115Quota(response("""{"quota":0,"total":5}""")))
        assertNull(read115Quota(response("""{"quota":6,"total":5}""")))
    }

    @Test fun downloadAndSaveFailuresAreNotCompletedTasks() {
        fun map(payload: String) = Pan115Mappers.toOfflineTask(response(payload))!!
        assertEquals(1, map("""{"info_hash":"demo","status":2,"move":-1}""").status)
        assertEquals(1, map("""{"info_hash":"demo","status":0,"display_status":"forbidden"}""").status)
        assertEquals(2, map("""{"info_hash":"demo","status":2,"move":1}""").status)
        assertTrue(map("""{"info_hash":"demo","status":4}""").active)
    }

    @Test fun badRowsDoNotBreakOtherRecordsOrBecomeDeletionTargets() = runBlocking {
        val rows = read115Tasks { response("""{"count":3,"page_count":1,"tasks":[{}, {"info_hash":" "},{"info_hash":"ok","status":-1}]}""") }
        assertEquals(listOf("ok"), rows.map { it.id })
        assertEquals(1, rows.single().status)
    }

    @Test fun recordRemovalDoesNotDeleteSavedFiles() {
        assertEquals(listOf("flag" to "0", "hash[0]" to "A", "hash[1]" to "B"),
            remove115RecordsForm(listOf("A", "A", "B")))
        assertTrue(runCatching { remove115RecordsForm(listOf(" ")) }.isFailure)
    }

    @Test fun pageCountIsNotCappedAtTwentyAndRowsAreDeduplicated() = runBlocking {
        val calls = mutableListOf<Int>()
        val result = read115Tasks { page ->
            calls += page
            response("""{"state":true,"page_count":"24","count":24,"tasks":[{"info_hash":"t$page","status":2},{"info_hash":"t1","status":2}]}""")
        }
        assertEquals(24, calls.size)
        assertEquals(24, result.size)
    }

    @Test fun respectsFirstPageOnlyForMagnetTrackingAndMapsWrappedTaskLists() = runBlocking {
        val tasks = read115Tasks(maxPages = 1) { page ->
            assertEquals(1, page)
            response("""{"state":true,"data":{"page_count":5,"tasks":[{"info_hash":"demo","status":0}]}}""")
        }
        assertTrue(tasks.single().active)
    }

    @Test fun emptyIsDistinctFromErrorsOrIncompletePages() = runBlocking {
        assertTrue(read115Tasks { response("""{"state":true,"count":0,"tasks":[]} """) }.isEmpty())
        for (s in listOf("{}", """{"state":false,"tasks":[]}""", """{"count":42,"tasks":[]}""",
            """{"state":true,"page_count":3,"tasks":[{"info_hash":"repeated"}]}""")) {
            assertTrue(runCatching { read115Tasks { response(s) } }.isFailure)
        }
    }

    @Test fun listingFallbackHandlesMethodMismatchButNotAuthOrCancellation() = runBlocking {
        val ok = response("""{"state":true,"count":0,"tasks":[]}""")
        var fallbackCount = 0
        assertEquals(ok, load115Page({ throw ApiException("HTTP 405", 405) }, { fallbackCount++; ok }))
        for (ex in listOf(CancellationException(), ApiException("登录失效", 401), ApiException("频繁", 429))) {
            val error = runCatching { load115Page({ throw ex }, { fallbackCount++; ok }) }.exceptionOrNull()
            assertSame(ex, error)
        }
        assertEquals(1, fallbackCount)
    }
}
