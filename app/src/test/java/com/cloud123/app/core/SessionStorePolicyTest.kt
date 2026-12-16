package com.cloud123.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SessionStorePolicyTest {
    @Test fun logoutMarkerBlocksAStillPersistedValidToken() {
        val stored = Session("persisted-token", Long.MAX_VALUE, "uuid")
        assertEquals(Session("", 0), sessionAfterLogoutMarker(stored, revoked = true))
        assertEquals(stored, sessionAfterLogoutMarker(stored, revoked = false))
        assertNotEquals(stored.token, sessionAfterLogoutMarker(stored, revoked = true).token)
    }
}
