package com.cloud123.app.core

import org.junit.Assert.*
import org.junit.Test

class AccountStorageKeysTest {
    @Test fun stableUidNamespacesNeverSharePreferenceNames() {
        val a = AccountStorageKeys.namespace(123)
        val b = AccountStorageKeys.namespace(456)
        assertEquals(a, AccountStorageKeys.namespace(123))
        assertNotEquals(a, b)
        assertTrue(a.matches(Regex("[a-f0-9]{64}")))
        assertNotEquals(AccountStorageKeys.preference("local_library", a), AccountStorageKeys.preference("local_library", b))
        assertNotEquals(AccountStorageKeys.preference("local_library", a), AccountStorageKeys.preference("local_library", "guest"))
    }
    @Test fun rejectsInvalidIdentityAndPathLikeNamespace() {
        for (uid in listOf(0L, -1L)) {
            try { AccountStorageKeys.namespace(uid); fail("invalid uid") } catch (_: IllegalArgumentException) { }
        }
        for (name in listOf("../other", "", "UID123", "a".repeat(63))) {
            try { AccountStorageKeys.preference("local_library", name); fail("invalid namespace") } catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun verifiedBindingRequiresSameUnexpiredSessionAndUid() {
        val now = System.currentTimeMillis()
        val session = Session("one-time-test-token", now + 60_000, "uuid-a")
        val binding = VerifiedAccountBinding.verified(session, 123, now)
        assertEquals(123L, binding.uid)
        assertTrue(binding.matches(session, now + 1))
        assertFalse(binding.matches(session.copy(token = "different"), now + 1))
        assertFalse(binding.matches(session.copy(loginUuid = "uuid-b"), now + 1))
        assertFalse(binding.matches(session.copy(expiresAt = now + 120_000), now + 1))
        assertFalse(binding.matches(session, session.expiresAt))
        assertFalse(binding.matches(session, now - 1))
        try {
            VerifiedAccountBinding.verified(session, 0, now)
            fail("invalid UID must not be cached")
        } catch (_: IllegalArgumentException) { }
    }
}
