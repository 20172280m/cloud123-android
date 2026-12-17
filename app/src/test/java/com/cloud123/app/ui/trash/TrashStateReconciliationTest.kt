package com.cloud123.app.ui.trash

import com.cloud123.app.model.PanFile
import org.junit.Assert.assertEquals
import org.junit.Test

class TrashStateReconciliationTest {
    private fun file(id: String) = PanFile(
        id = id, name = "file$id", isFolder = false, size = 1, downloadSize = 1,
        modifiedAt = 0, createdAt = 0, isSystem = false, parentId = "0", etag = "",
        s3KeyFlag = "", downloadUrl = "", thumbnail = "", directLink = 0, liveSize = 0, liveLink = "",
        trashed = true,
    )

    @Test fun successfulRestoreRemovesOnlyRestoredRowsBeforeRefreshCompletes() {
        val items = listOf(file("1"), file("2"), file("3"))
        assertEquals(listOf("1", "3"), removeRestoredTrashItems(items, listOf("2")).map { it.id })
        assertEquals(items.map { it.id }, removeRestoredTrashItems(items, emptyList()).map { it.id })
    }
}
