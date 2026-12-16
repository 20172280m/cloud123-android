package com.cloud123.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchHistoryStoreTest {
    @Test
    fun malformedHistoryIsPreservedAndReadOnly() {
        val raw = "[\"old term\",broken]"
        val decoded = decodeSearchHistory(raw)
        assertTrue(decoded.terms.isEmpty())
        assertEquals(raw, decoded.corruptRaw)
    }

    @Test
    fun nonStringHistoryEntryIsNotRewrittenAsSearchTerm() {
        val raw = "[\"old term\",42]"
        val decoded = decodeSearchHistory(raw)
        assertTrue(decoded.terms.isEmpty())
        assertEquals(raw, decoded.corruptRaw)
    }

    @Test
    fun validHistoryKeepsTermOrderAndFiltersBlankValues() {
        val decoded = decodeSearchHistory("[\"first\",\"\",\"second\"]")
        assertEquals(listOf("first", "second"), decoded.terms)
        assertFalse(decoded.corruptRaw != null)
    }
}
