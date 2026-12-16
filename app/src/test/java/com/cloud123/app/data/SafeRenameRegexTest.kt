package com.cloud123.app.data

import org.junit.Assert.*
import org.junit.Test

class SafeRenameRegexTest {
    @Test fun supportsCapturesFirstOnlyAndCaseFlags() {
        assertEquals("E01 E02", SafeRenameRegex.replace("e01 e02", "e([0-9]+)", "E$1", false, false))
        assertEquals("E01 e02", SafeRenameRegex.replace("e01 e02", "e([0-9]+)", "E$1", false, true))
        assertEquals("E01", SafeRenameRegex.replace("E01", "e([0-9]+)", "X", true, false))
    }
    @Test fun nestedRepetitionDoesNotUseBacktracking() {
        val text = "a".repeat(4000) + "!"
        assertEquals(text, SafeRenameRegex.replace(text, "(a+)+$", "x", true, false))
    }
    @Test fun rejectsUnsupportedSyntaxAndLargeExpansion() {
        for (pattern in listOf("(?<=a)b", "(a)\\1", "a".repeat(513))) {
            try { SafeRenameRegex.validate(pattern); fail("must reject") } catch (_: IllegalArgumentException) { }
        }
        try { SafeRenameRegex.replace("a".repeat(100), "a", "x".repeat(100), true, false); fail("limit") }
        catch (_: IllegalArgumentException) { }
    }
}
