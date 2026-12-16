package com.cloud123.app.data

import org.junit.Assert.*
import org.junit.Test

class UploadResumePlanTest {
    @Test fun acceptsOnlyServerConfirmedExactLengths() {
        assertEquals(setOf(0, 2), UploadResumePlan.validParts(25, 10, listOf(RemoteUploadPart(1, 10), RemoteUploadPart(2, 9), RemoteUploadPart(3, 5))))
    }
    @Test fun rejectsOutOfRangeAndDeduplicates() {
        assertEquals(setOf(0), UploadResumePlan.validParts(10, 5, listOf(RemoteUploadPart(0, 5), RemoteUploadPart(1, 5), RemoteUploadPart(1, 5), RemoteUploadPart(3, 5))))
    }
    @Test fun lastPartMustNotExceedExpectedSize() { assertEquals(emptySet<Int>(), UploadResumePlan.validParts(25, 10, listOf(RemoteUploadPart(3, 10)))) }
    @Test fun emptyRemoteListMeansReuploadAll() { assertTrue(UploadResumePlan.validParts(20, 10, emptyList()).isEmpty()) }
    @Test fun sessionExpiresAfterSevenDays() {
        assertTrue(UploadResumePlan.sessionValid(100, 100 + UploadResumePlan.SESSION_TTL_MS))
        assertFalse(UploadResumePlan.sessionValid(100, 101 + UploadResumePlan.SESSION_TTL_MS))
        assertFalse(UploadResumePlan.sessionValid(200, 100))
        assertFalse(UploadResumePlan.sessionValid(0, 100))
    }
    @Test fun normalizesReturnedMd5() { UploadResumePlan.verifyEtag("AbCd", "\"abcd\""); UploadResumePlan.verifyEtag("AbCd", "") }
    @Test(expected = IllegalArgumentException::class) fun rejectsHashMismatch() { UploadResumePlan.verifyEtag("abcd", "efgh") }
    @Test fun mergeIntentAlwaysRemainsQueryOnly() {
        assertTrue(UploadResumePlan.queryOnly(255))
        for (status in listOf(0, 1, 2, -1)) assertFalse(UploadResumePlan.queryOnly(status))
        assertFalse(UploadResumePlan.sessionValid(100, 101 + UploadResumePlan.SESSION_TTL_MS))
        // 上传TTL过期与来源重读都不应改变merge意图；调用方必须先分流到queryOnly。
        assertTrue(UploadResumePlan.queryOnly(255))
    }

}
