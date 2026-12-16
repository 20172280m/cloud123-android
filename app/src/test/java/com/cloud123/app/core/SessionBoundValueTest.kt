package com.cloud123.app.core

import org.junit.Assert.*
import org.junit.Test

class SessionBoundValueTest {
    @Test fun changedSessionNeverSeesPreviousVerification() {
        var session = "accountA:login1"
        val value = SessionBoundValue<Long> { session }
        assertNull(value.get())
        value.set(123)
        assertEquals(123L, value.get())
        session = "accountB:login1"
        assertNull(value.get())
        session = "accountA:login1"
        assertNull(value.get())
        session = "accountB:login1"
        value.set(456)
        session = "accountA:login2"
        assertNull(value.get())
        value.clear()
        session = "accountB:login1"
        assertNull(value.get())
    }
}
