package com.cloud123.app.data

import com.cloud123.app.core.CloudProvider
import com.cloud123.app.core.supportsCloudOffline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OfflineCenterTest {
    private fun task(id: String, status: Int) = OfflineTask(id, "任务", 5L, 0, 0, 0, status, "", 0, 0, 1)
    private val tasks = (0..4).map { task("$it", it) }

    @Test fun supportedDrivesShareTheSameThreeExclusiveFilters() {
        assertEquals(setOf(CloudProvider.CLOUD123, CloudProvider.GUANGYA, CloudProvider.PAN115, CloudProvider.PIKPAK),
            CloudProvider.entries.filter { it.supportsCloudOffline }.toSet())
        val groups = OfflineOverview(tasks + tasks[1])
        assertEquals(listOf("0", "3", "4"), groups.items(OfflineFilter.ACTIVE).map { it.id })
        assertEquals(listOf("1"), groups.items(OfflineFilter.FAILED).map { it.id })
        assertEquals(listOf("2"), groups.items(OfflineFilter.DONE).map { it.id })
        assertEquals(5, groups.tasks.size)
    }

    @Test fun clearOnlyIncludesConfirmedIdsStillInCategory() = runBlocking {
        val original = OfflineOverview(tasks)
        val changed = OfflineOverview(tasks + task("new", 0))
        val received = mutableListOf<String>()
        clearOfflineRecords(original.items(OfflineFilter.ACTIVE), OfflineFilter.ACTIVE,
            changed.tasks.map { if (it.id == "0") it.copy(status = 2) else it }) { received += it }
        assertEquals(listOf("3", "4"), received)
        received.clear()
        clearOfflineRecords(tasks, null, changed.tasks) { received += it }
        assertEquals(tasks.map { it.id }, received)
    }

    @Test fun clearAllSkipsChangedStatesAndReusedIdsAndReportsPartialFailures() = runBlocking {
        val changed = listOf(tasks[0].copy(status = 2), tasks[1].copy(createdAt = 7), tasks[2])
        val confirmed = mutableListOf<String>()
        clearOfflineRecords(tasks, null, changed) { ids -> confirmed += ids }
        assertEquals(listOf("2"), confirmed)
        val many = (1..75).map { task("id$it", 1) }
        var calls = 0
        val failure = runCatching { clearOfflineRecords(many, null, many) { if (++calls > 1) error("partial") } }
        assertTrue(failure.exceptionOrNull()?.message.orEmpty().contains("已清理 50 条"))
    }

    @Test fun clearBatchesIdsWithoutDuplicatesAndStopsOnCancel() = runBlocking {
        val many = (1..115).map { task("id$it", 1) }
        val received = mutableListOf<String>()
        clearOfflineRecords(many + many, OfflineFilter.FAILED, many) { ids ->
            assertTrue(ids.size <= 50)
            received += ids
        }
        assertEquals(many.map { it.id }, received)
        var calls = 0
        val err = runCatching { clearOfflineRecords(many, null, many) { calls++; throw CancellationException() } }
        assertTrue(err.exceptionOrNull() is CancellationException)
        assertEquals(1, calls)
    }
}
