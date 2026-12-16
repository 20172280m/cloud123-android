package com.cloud123.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Test

class SharedLinkSavePendingTest {
    @Test fun pendingKeyIsStableOpaqueAndShareSpecific() {
        val key = sharedSavePendingKey("public-share-key")
        assertEquals(key, sharedSavePendingKey("public-share-key"))
        assertNotEquals("public-share-key", key)
        assertNotEquals(key, sharedSavePendingKey("other-share-key"))
        assertFalse(key.contains("public-share-key"))
    }
}
