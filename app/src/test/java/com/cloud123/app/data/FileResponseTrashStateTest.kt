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
}
