package com.cloud123.app.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class FastlinkImportTest {
    private val etag = "0123456789abcdef0123456789abcdef"

    @Test
    fun seedExpansionBudgetStopsExactlyAtLimit() {
        val budget = FastlinkExpansionBudget(2)
        assertTrue(budget.admit())
        assertTrue(budget.admit())
        assertTrue(!budget.admit())
        assertTrue(!budget.admit())
    }

    @Test
    fun directoryTimeoutIsNotClassifiedAsDefiniteRejection() {
        assertTrue(fastlinkRequestOutcomeUnknown(com.cloud123.app.core.ApiException("timeout", 408)))
        assertTrue(!fastlinkMkdirFailureIsDefinite(com.cloud123.app.core.ApiException("timeout", 408)))
        assertTrue(fastlinkRequestOutcomeUnknown(com.cloud123.app.core.ApiException("server error", 500)))
        assertTrue(!fastlinkRequestOutcomeUnknown(com.cloud123.app.core.ApiException("rate limited", 429)))
        assertTrue(fastlinkMkdirFailureIsDefinite(com.cloud123.app.core.ApiException("bad request", 400)))
    }

    @Test
    fun generationTargetLimitMatchesSupportedBatchSize() {
        assertTrue(fastlinkGenerationTargetCountAllowed(MAX_FASTLINK_GENERATION_TARGETS))
        assertTrue(!fastlinkGenerationTargetCountAllowed(MAX_FASTLINK_GENERATION_TARGETS + 1))
        assertTrue(!fastlinkGenerationTargetCountAllowed(-1))
    }

    @Test
    fun generationFileBudgetRejectsAggregateOverflowAndReleasesFailedReservation() {
        val budget = FastlinkGenerationBudget(3)
        assertTrue(budget.reserve(2))
        assertTrue(!budget.reserve(2))
        budget.release(2)
        assertTrue(budget.reserve(3))
    }

    @Test
    fun fastlinkJsonTokenBudgetIgnoresPunctuationInsideStrings() {
        val text = "{\"note\":\"${",:[{}]".repeat(2_000)}\",\"files\":[]}"
        assertTrue(!fastlinkJsonExceedsTokenBudget(text))
    }

    @Test
    fun fastlinkJsonTokenBudgetRejectsManyNodesBeforeJsonParsing() {
        val text = "[" + (1..400_000).joinToString(",") + "]"
        assertTrue(fastlinkJsonExceedsTokenBudget(text))
    }

    @Test
    fun fastlinkJsonTokenBudgetRejectsExtremeNestingBeforeParsing() {
        val text = "[".repeat(65) + "0" + "]".repeat(65)
        assertTrue(fastlinkJsonExceedsTokenBudget(text))
    }

    @Test
    fun parsesJsonWithBase62EtagAndCommonPath() {
        val json = """
            {"commonPath":"Series/","usesBase62EtagsInExport":true,
             "files":[{"path":"S01/E01.mkv","etag":"${hexToBase62(etag)}","size":123}]} 
        """.trimIndent()
        val parsed = parseFastlinkInput(json)
        assertEquals(1, parsed.files.size)
        assertEquals("Series/S01/E01.mkv", parsed.files.single().path)
        assertEquals(etag, parsed.files.single().etag)
        assertEquals(123L, parsed.files.single().size)
    }

    @Test
    fun parsesV1V2AndMultipleLines() {
        val b62 = hexToBase62(etag)
        val v2 = "123FLCPV2\$Series/%$b62#12#S01/E01.mkv"
        val v1 = "123FLCPV1\$%$etag#0#empty.txt"
        val parsed = parseFastlinkInput("$v2\n$v1")
        assertEquals(2, parsed.files.size)
        assertEquals("Series/S01/E01.mkv", parsed.files[0].path)
        assertEquals(0L, parsed.files[1].size)
        assertEquals(etag, parsed.files[1].etag)
    }

    @Test
    fun parsesFsLinkV2Base62AndArrayTriples() {
        val text = "123FSLinkV2\$${hexToBase62(etag)}#9#file.mkv"
        assertEquals(etag, parseFastlinkInput(text).files.single().etag)
        val array = "[[\"$etag\",\"9\",\"a/b.txt\"]]"
        assertEquals("a/b.txt", parseFastlinkInput(array).files.single().path)
    }

    @Test
    fun parsesBase64ShareFileAndBuildsParentPath() {
        val raw = """[
            {"FileId":"10","FileName":"Folder","Type":1,"Size":0,"Etag":"","ParentFileId":"0"},
            {"FileId":"11","FileName":"item.bin","Type":0,"Size":7,"Etag":"$etag","ParentFileId":"10"}
        ]"""
        val encoded = Base64.getEncoder().encodeToString(raw.toByteArray())
        val parsed = parseFastlinkInput(encoded)
        assertEquals(1, parsed.files.size)
        assertEquals("Folder/item.bin", parsed.files.single().path)
    }

    @Test
    fun rejectsAbsoluteAndTraversalPathsButCountsInvalidRows() {
        val json = """{"files":[
            {"path":"../escape.txt","etag":"$etag","size":1},
            {"path":"/absolute.txt","etag":"$etag","size":1},
            {"path":"ok.txt","etag":"bad","size":1}
        ]}"""
        val parsed = parseFastlinkInput(json)
        assertTrue(parsed.files.isEmpty())
        assertEquals(3, parsed.invalid)
        assertNull(cleanImportPath("a/../../b"))
    }

    @Test
    fun conflictingDuplicatePathsAreAllRejected() {
        val json = """{"files":[
            {"path":"same.txt","etag":"$etag","size":1},
            {"path":"same.txt","etag":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","size":1},
            {"path":"same.txt","etag":"$etag","size":1}
        ]}"""
        val parsed = parseFastlinkInput(json)
        assertTrue(parsed.files.isEmpty())
        assertEquals(3, parsed.invalid)
    }

    @Test
    fun seedPathConflictRejectsEveryConflictingRecord() {
        val first = FastlinkEntry("same.mkv", etag, 10)
        val different = FastlinkEntry("same.mkv", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", 10)
        val plan = planFastlinkLeaves(listOf(first, different, first))
        assertTrue(plan.entries.isEmpty())
        assertEquals(3, plan.conflicts.size)
        assertEquals(listOf(first), planFastlinkLeaves(listOf(first, first)).entries)
    }

    @Test
    fun parentAndSearchChildSelectionIsDeduplicated() = runBlocking {
        val folder = SharedLinkFile("10", "folder", true, 0, "")
        val nestedFolder = SharedLinkFile("11", "nested", true, 0, "")
        val nestedFile = SharedLinkFile("12", "nested-file", false, 1, etag)
        val deepFile = SharedLinkFile("13", "deep-file", false, 1, etag)
        val independent = SharedLinkFile("20", "independent", false, 1, etag)
        val calls = mutableListOf<String>()
        val result = normalizeSharedSelection(listOf(folder, nestedFolder, nestedFile, deepFile, independent)) { id ->
            calls += id
            when (id) {
                "10" -> listOf(nestedFolder, nestedFile)
                "11" -> listOf(deepFile)
                else -> emptyList()
            }
        }
        assertEquals(listOf("10", "20"), result.map { it.id })
        assertEquals(setOf("10", "11"), calls.toSet())
    }

    @Test
    fun incompleteParentScanFailsClosed() = runBlocking {
        val folder = SharedLinkFile("10", "folder", true, 0, "")
        val child = SharedLinkFile("11", "child", false, 1, etag)
        try {
            normalizeSharedSelection(listOf(folder, child)) { error("offline") }
            throw AssertionError("must fail closed")
        } catch (expected: IllegalStateException) {
            assertEquals("offline", expected.message)
        }
    }

    private fun hexToBase62(hex: String): String {
        val alphabet = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        var number = java.math.BigInteger(hex, 16)
        val out = StringBuilder()
        val radix = java.math.BigInteger.valueOf(62)
        while (number > java.math.BigInteger.ZERO) {
            val (quotient, remainder) = number.divideAndRemainder(radix)
            out.append(alphabet[remainder.toInt()])
            number = quotient
        }
        return out.reverse().toString()
    }
}
