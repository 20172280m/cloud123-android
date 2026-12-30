package com.cloud123.app.ui.storage

import com.cloud123.app.model.PanFile
import com.cloud123.app.ui.components.*
import org.junit.Assert.*
import org.junit.Test

class RecentCoverTest {
    private val file = PanFile("20", "demo.mp4", false, 90, 90, 34, 30, false, "4", "etag", "privateKey",
        "https://example.org/temporary", "https://example.org/preview", 0, 0, "")

    @Test fun recentReopenMovesToFrontAndLimitsToTwenty() {
        val items = (1..24).fold(emptyList<OpenedFile>()) { list, i ->
            mergeRecentFile(list, OpenedFile(file.copy(id = i.toString()), i.toLong()))
        }
        val newer = mergeRecentFile(items, OpenedFile(file, 123L))
        assertEquals(20, newer.size)
        assertEquals(20, newer.distinctBy { it.file.id }.size)
        assertEquals("20", newer.first().file.id)
        assertEquals(123L, newer.first().opened)
    }

    @Test fun persistedRowsExcludeTransientLinksAndRecoverFromBadInput() {
        val raw = encodeRecentFiles(listOf(OpenedFile(file, 123L)))
        assertFalse(raw.contains("privateKey"))
        assertFalse(raw.contains("example.org"))
        val item = decodeRecentFiles(raw).single()
        assertTrue(matchesHistoryFile(file, item.file))
        assertEquals(123L, item.opened)
        assertTrue(decodeRecentFiles("broken").isEmpty())
    }

    @Test fun coverIdentityRequiresSameAccountAndSameFileVersion() {
        assertNotEquals(previewKey("one",file), previewKey("two",file))
        assertEquals(previewKey("one",file), previewKey("one",file.copy(thumbnail="",downloadUrl="")))
        assertFalse(matchesHistoryFile(file, file.copy(size=91)))
        assertFalse(matchesHistoryFile(file, file.copy(etag="new")))
        assertFalse(matchesHistoryFile(file, file.copy(trashed=true)))
        assertFalse(matchesHistoryFile(file, file.copy(isFolder=true)))
        assertTrue(matchesHistoryFile(file.copy(etag=file.id), file))
    }

    @Test fun previewSkipsSolidBlackAndNeverSeeksBeyondShortClips() {
        assertFalse(hasColorRange(IntArray(50)))
        assertFalse(hasColorRange(intArrayOf(0,1,2,3)))
        assertTrue(hasColorRange(intArrayOf(0,0xffffff)))
        assertEquals(2400L, previewPositions(800000).first())
        assertTrue(previewPositions(50).all { it in 0L until 50L })
    }
}
