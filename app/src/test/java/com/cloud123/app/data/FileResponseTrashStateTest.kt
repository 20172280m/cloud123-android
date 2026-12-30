package com.cloud123.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileResponseTrashStateTest {
    private fun json(raw: String) = Json.parseToJsonElement(raw).jsonObject

    @Test fun explicitNormalListFlagOverridesStaleTrashTimestamp() {
        val state = FileResponse.trashState(json("""{"Trashed":false,"TrashAt":"1700000000"}"""))
        assertFalse(state.trashed)
        assertEquals(0L, state.trashedAt)
    }

    @Test fun explicitRecycleFlagRetainsTrashTimestamp() {
        val state = FileResponse.trashState(json("""{"trashed":1,"TrashedAt":"1700000000"}"""))
        assertTrue(state.trashed)
        assertEquals(1_700_000_000_000L, state.trashedAt)
    }

    @Test fun timestampStillIdentifiesTrashWhenFlagIsAbsent() {
        val state = FileResponse.trashState(json("""{"TrashAt":"1700000000"}"""))
        assertTrue(state.trashed)
        assertEquals(1_700_000_000_000L, state.trashedAt)
    }

    @Test fun recycleListKeepsTrashedAtEvenWhenTrashedFlagIsFalse() {
        val row = json(
            """{"FileId":1,"FileName":"demo","Type":1,"ParentFileId":0,"Trashed":false,"TrashedAt":"2026-12-29 22:34:47","UpdateAt":"2026-12-29T22:34:52+08:00"}""",
        )
        val normal = toPanFile(row)
        assertFalse(normal.trashed)
        assertEquals(0L, normal.trashedAt)

        val recycled = toPanFile(row, inTrashList = true)
        assertTrue(recycled.trashed)
        assertEquals(parseDateTime("2026-12-29 22:34:47"), recycled.trashedAt)
    }

    @Test fun recycleListFallsBackToTrashAtThenUpdateAtWhenTrashedAtIsEmpty() {
        val withTrashAt = json(
            """{"FileId":2,"FileName":"a.mkv","Type":0,"ParentFileId":0,"Trashed":false,"TrashedAt":"","TrashAt":"2026-12-28 10:00:00","UpdateAt":"2026-12-29T22:34:52+08:00"}""",
        )
        assertEquals(parseDateTime("2026-12-28 10:00:00"), toPanFile(withTrashAt, inTrashList = true).trashedAt)

        val withUpdateAt = json(
            """{"FileId":3,"FileName":"b.mkv","Type":0,"ParentFileId":0,"Trashed":false,"TrashedAt":"","UpdateAt":"2026-12-29T22:34:52+08:00"}""",
        )
        assertEquals(parseDateTime("2026-12-29T22:34:52+08:00"), toPanFile(withUpdateAt, inTrashList = true).trashedAt)
    }
}
