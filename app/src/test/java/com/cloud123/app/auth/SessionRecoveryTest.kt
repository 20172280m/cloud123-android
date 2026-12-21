package com.cloud123.app.auth

import com.cloud123.app.core.Session
import com.cloud123.app.core.SessionPersistence
import com.cloud123.app.transferOwnerToClear
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class SessionRecoveryTest {
    private class Fake(var saved: Session) : SessionPersistence {
        var readError: Exception? = null
        var clearError = false
        var clears = 0
        override suspend fun load(): Session {
            readError?.let { throw it }
            return saved
        }
        override suspend fun save(session: Session) { saved = session }
        override suspend fun clear() {
            clears++
            if (clearError) throw IOException("disk full")
            saved = Session("", 0)
        }
    }

    @Test fun onlyVerifiedExplicitLogoutCanDiscardTransfers() {
        assertNull(transferOwnerToClear("a", false))
        assertNull(transferOwnerToClear("guest", true))
        assertEquals("a", transferOwnerToClear("a", true))
        assertNotEquals("b", transferOwnerToClear("a", true))
    }

    @Test fun coldStartWithLegacyTokenOnlyLeavesStorageUntouched() = runBlocking {
        val fake = Fake(Session("expired", 1))
        val auth = AuthRepository(fake)
        auth.restore()
        assertEquals(AuthState.LoggedOut, auth.state.value)
        assertNull(auth.currentTokenOrNull())
        assertEquals(0, fake.clears)
        assertEquals(Session("expired", 1), fake.saved)
    }

    @Test fun expiredStoredTokenIsClearedBeforeShowingLogin() = runBlocking {
        val fake = Fake(Session("expired-token", 1, "old-uuid"))
        val auth = AuthRepository(fake)
        auth.restore()
        assertEquals(AuthState.LoggedOut, auth.state.value)
        assertNull(auth.currentTokenOrNull())
        assertEquals(1, fake.clears)
        assertEquals(Session("", 0), fake.saved)
    }

    @Test fun failedExpiredTokenClearWarnsButKeepsExpiredSessionOutOfMemory() = runBlocking {
        val fake = Fake(Session("expired-token", 1, "old-uuid")).apply { clearError = true }
        val auth = AuthRepository(fake)
        auth.restore()
        assertEquals(AuthState.LoggedOut, auth.state.value)
        assertNull(auth.currentTokenOrNull())
        assertNotNull(auth.takeStorageWarning())
    }

    @Test fun storageReadFailureLeavesLoginAvailable() = runBlocking {
        val fake = Fake(Session("", 0)).apply { readError = IOException("unreadable") }
        val auth = AuthRepository(fake)
        auth.restore()
        assertEquals(AuthState.LoggedOut, auth.state.value)
        assertNotNull(auth.takeStorageWarning())
        assertNull(auth.takeStorageWarning())
    }

    @Test fun staleResponseIgnoredAndClearFailureDoesNotRestoreFromDisk() = runBlocking {
        val fake = Fake(Session("current", Long.MAX_VALUE)).apply { clearError = true }
        val auth = AuthRepository(fake)
        auth.restore()
        auth.invalidate("old")
        assertEquals("current", auth.requireToken())
        auth.invalidate("current")
        auth.restore()
        assertEquals(1, fake.clears)
        assertEquals(AuthState.LoggedOut, auth.state.value)
        assertNotNull(auth.takeStorageWarning())
    }

    @Test fun cancellationDuringRestoreStillPropagates() = runBlocking {
        val fake = Fake(Session("", 0)).apply { readError = CancellationException("stop") }
        val auth = AuthRepository(fake)
        try {
            auth.restore()
            fail("expected cancellation")
        } catch (_: CancellationException) {
            assertEquals(AuthState.Loading, auth.state.value)
        }
    }
}
