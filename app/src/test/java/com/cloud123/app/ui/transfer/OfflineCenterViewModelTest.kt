package com.cloud123.app.ui.transfer

import com.cloud123.app.data.OfflineApi.Companion.OfflineListPage
import com.cloud123.app.data.OfflineFilter
import com.cloud123.app.data.OfflineTask
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class OfflineCenterViewModelTest {
    private fun task(id: String, status: Int = 1) = OfflineTask(id, "演示", 1, 0, 0, 0, status, "", 10, 0, 1)
    private val rows = listOf(task("failed"), task("done", 2), task("active", 0))

    private fun page(items: List<OfflineTask>, more: Boolean = false) = OfflineListPage(items, more)

    @Test fun oneRequestOnEntryAndOnlyOneMorePerScrollEvenWithRepeatedSignals() = runBlocking {
        val calls = mutableListOf<Int>()
        val gate = CompletableDeferred<Unit>()
        val model = OfflineCenterViewModel(this, { number ->
            calls += number
            if (number == 2) gate.await()
            page((1..115).map { task("$number-$it", 2) }, number < 3)
        }, {})
        model.refresh(); yield(); model.refresh(); yield()
        assertEquals(listOf(1), calls)
        assertEquals(115, model.overview?.tasks?.size)
        assertTrue(model.hasMore)
        model.loadMore(); model.loadMore(); yield()
        assertTrue(model.loadingMore)
        gate.complete(Unit); yield()
        assertEquals(listOf(1, 2), calls)
        assertEquals(230, model.overview?.tasks?.size)
        model.loadMore(); yield(); model.loadMore(); yield()
        assertEquals(listOf(1, 2, 3), calls)
        assertEquals(345, model.overview?.tasks?.size)
        assertFalse(model.hasMore)
    }

    @Test fun appendFailureRetriesSamePageDeduplicatesAndKeepsTheList() = runBlocking {
        val calls = mutableListOf<Int>()
        val model = OfflineCenterViewModel(this, { n ->
            calls += n
            if (calls.size == 2) error("网络中断")
            if (n == 1) page(rows.take(2), true) else page(rows.drop(1))
        }, {})
        model.refresh(); yield(); model.loadMore(); yield()
        assertEquals(rows.take(2), model.overview?.tasks)
        assertTrue(model.moreError.isNotBlank())
        model.loadMore(); yield()
        assertEquals(listOf(1,2,2), calls)
        assertEquals(rows, model.overview?.tasks)
        assertEquals("", model.moreError)
        assertFalse(model.hasMore)
    }

    @Test fun refreshingOnlyReadsFirstPageAndResetsCursorOnExplicitRefresh() = runBlocking {
        val calls = mutableListOf<Int>()
        val model = OfflineCenterViewModel(this, { n ->
            calls += n
            if (n == 1) page(rows.take(2), true) else page(rows.drop(2))
        }, {})
        model.refresh(); yield(); model.loadMore(); yield()
        model.refresh(force = true, manual = true); yield()
        assertEquals(listOf(1,2,1), calls)
        assertEquals(rows.take(2), model.overview?.tasks)
        assertTrue(model.hasMore)
        val other = OfflineCenterViewModel(this, { page(emptyList()) }, {})
        assertNull(other.overview)
    }

    @Test fun failedRefreshKeepsFullHistoryInsteadOfReplacingItWithOnePage() = runBlocking {
        var reads = 0
        val model = OfflineCenterViewModel(this, {
            if (++reads > 1) error("加载失败")
            page(rows)
        }, {})
        model.refresh(); yield(); model.refresh(force = true); yield()
        assertEquals(rows, model.overview?.tasks)
        assertTrue(model.error.isNotEmpty())
        assertFalse(model.hasMore)
    }

    @Test fun clearVerifiesOnlyAffectedPageAndNextScrollDoesNotSkipShiftedRecords() = runBlocking {
        val server = (1..250).map { task("row$it") }.toMutableList()
        val requests = mutableListOf<Int>()
        val model = OfflineCenterViewModel(this, { n ->
            requests += n
            page(server.drop((n - 1) * 115).take(115), n * 115 < server.size)
        }, { ids -> server.removeAll { it.id in ids } })
        model.refresh(); yield(); model.loadMore(); yield()
        model.clear(server.take(3), OfflineFilter.FAILED); yield()
        assertEquals(listOf(1, 2, 1), requests)
        assertEquals(server.take(227), model.overview?.tasks)
        assertTrue(model.hasMore)
        model.loadMore(); yield()
        assertEquals(server.take(230), model.overview?.tasks)
        model.loadMore(); yield()
        assertEquals(server, model.overview?.tasks)
        assertFalse(model.hasMore)
    }

    @Test fun clearingWholeFirstPageKeepsUnseenRowsAndRestartsPageNumber() = runBlocking {
        val server = (1..230).map { task("row$it") }.toMutableList()
        val calls = mutableListOf<Int>()
        val model = OfflineCenterViewModel(this, { n ->
            calls += n
            page(server.take(115), server.size > 115)
        }, { ids -> server.removeAll { it.id in ids } })
        model.refresh(); yield()
        model.clear(model.overview!!.tasks, null); yield()
        assertTrue(model.hasMore)
        assertEquals(115, server.size)
        assertTrue(model.overview!!.tasks.isEmpty())
        model.loadMore(); yield()
        assertEquals(listOf(1, 1, 1), calls)
        assertEquals(server, model.overview?.tasks)
        assertFalse(model.hasMore)
    }

    @Test fun refreshCancelsInFlightAppendWithoutPublishingLateRows() = runBlocking {
        var reads = 0
        val model = OfflineCenterViewModel(this, { n ->
            if (n == 2) awaitCancellation()
            page(listOf(task("row" + ++reads)), true)
        }, {})
        model.refresh(); yield(); model.loadMore(); yield()
        model.refresh(force = true, manual = true); yield()
        assertFalse(model.loadingMore)
        assertFalse(model.refreshing)
        assertEquals("row2", model.overview?.tasks?.single()?.id)
    }

    @Test fun duplicateOnlyPageFailsAndDoesNotWalkFurther() = runBlocking {
        val calls = mutableListOf<Int>()
        val model = OfflineCenterViewModel(this, { n -> calls += n; page(rows, true) }, {})
        model.refresh(); yield(); model.loadMore(); yield()
        assertEquals(rows, model.overview?.tasks)
        assertTrue(model.moreError.isNotEmpty())
        model.loadMore(); yield()
        assertEquals(listOf(1, 2, 2), calls)
    }

    @Test fun clearHidesImmediatelyRestoresChangedAndKeepsNewRecords() = runBlocking {
        val newer = listOf(rows[0].copy(status = 2), rows[1], task("new"), rows[2])
        val gate = CompletableDeferred<Unit>()
        val removed = mutableListOf<String>()
        var reads = 0
        val model = OfflineCenterViewModel(this, { page(if (++reads == 1) rows else { gate.await(); newer }) }, { removed.addAll(it) })
        model.refresh(); yield()
        model.clear(rows.take(2), null)
        assertEquals(rows.takeLast(1), model.overview?.tasks)
        model.clear(rows, null)
        gate.complete(Unit); yield()
        assertEquals(listOf("done"), removed)
        assertEquals(newer.filterNot { it.id == "done" }, model.overview?.tasks)
        assertEquals(2, reads)
        assertFalse(model.busy)
    }

    @Test fun keepsOnlyUnconfirmedRowsWhenLaterBatchFails() = runBlocking {
        val many = (0..53).map { task("id$it") }
        var calls = 0
        val model = OfflineCenterViewModel(this, { page(many) }, { if (++calls == 2) error("第二批失败") })
        model.refresh(); yield(); model.clear(many, OfflineFilter.FAILED); yield()
        assertEquals(many.drop(50), model.overview?.tasks)
        assertTrue(model.notice.contains("50"))
        assertFalse(model.busy)
    }

    @Test fun failedRecheckNeverDeletesAnythingAndRestoresSelection() = runBlocking {
        var reads = 0
        val model = OfflineCenterViewModel(this, { if (++reads > 1) error("连接中断"); page(rows) }, { fail("不应删除") })
        model.refresh(); yield(); model.clear(rows, null); yield()
        assertEquals(rows, model.overview?.tasks)
        assertEquals("连接中断", model.notice)
    }

    @Test fun rejectedAccountNeverLeavesRowsHiddenOrSendsDelete() = runBlocking {
        var valid = true
        var reads = 0
        val model = OfflineCenterViewModel(this, { reads++; page(rows) }, { fail("不应删除") },
            checkAccount = { check(valid) { "账号已切换" } })
        model.refresh(); yield()
        valid = false
        model.clear(rows, null); yield()
        assertEquals(rows, model.overview?.tasks)
        assertEquals(1, reads)
        assertFalse(model.busy)
        assertEquals("账号已切换", model.notice)
    }

    @Test fun switchedAccountDuringRecheckCannotPublishOtherUsersRows() = runBlocking {
        var valid = true
        var reads = 0
        val model = OfflineCenterViewModel(this, {
            page(if (++reads == 1) rows else { valid = false; rows + task("other-account") })
        }, { fail("不应删除") }, checkAccount = { check(valid) { "账号已切换" } })
        model.refresh(); yield()
        model.clear(rows, null); yield()
        assertEquals(rows, model.overview?.tasks)
        assertFalse(model.busy)
        assertEquals("账号已切换", model.notice)
    }
}
