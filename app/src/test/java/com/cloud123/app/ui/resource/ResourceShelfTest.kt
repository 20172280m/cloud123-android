package com.cloud123.app.ui.resource

import org.junit.Assert.*
import org.junit.Test

class ResourceShelfTest {
    private val a = ShelfItem("mikan", "1", "海风", status = "第 1 集")
    private val b = a.copy(owner = "lumen")

    @Test fun recentReopensSameItemWithoutMixingSites() {
        val changed = a.copy(title = "新标题")
        assertEquals(listOf(changed, b), putRecent(listOf(b, a), changed))
        assertEquals(80, (1..95).fold(emptyList<ShelfItem>()) { old, i -> putRecent(old, a.copy(id = i.toString())) }.size)
    }

    @Test fun reopeningDoesNotCreateAnUpdateAndLateRefreshCannotResubscribe() {
        val old = a.copy(changed = 42L)
        val same = mergeSubscriptions(listOf(old), listOf(a), 60L).single()
        assertEquals(42L, same.changed)
        val newer = a.copy(status = "第 2 集")
        val refreshed = mergeSubscriptions(listOf(old, b), listOf(newer), 72L)
        assertEquals(72L, refreshed.first().changed)
        assertEquals(b, refreshed.last())
        assertTrue(mergeSubscriptions(emptyList(), listOf(newer), 81L).isEmpty())
    }

    @Test fun restoreHandlesBadRowsAndNeverPersistsSearchPayloads() {
        val item = a.copy(ref = "movie", changed = 76L)
        assertEquals(listOf(item), decodeShelf(encodeShelf(listOf(item))))
        assertTrue(decodeShelf("not-json").isEmpty())
        assertTrue(decodeShelf("[{},23]").isEmpty())
        assertEquals("[]", encodeShelf(listOf(item.copy(owner = "catalog", payload = "private"))))
    }
}
