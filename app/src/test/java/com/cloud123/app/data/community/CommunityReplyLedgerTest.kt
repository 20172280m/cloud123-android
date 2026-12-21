package com.cloud123.app.data.community

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityReplyLedgerTest {
    private val now = 1_700_000_000_000L

    @Test fun confirmedFailureReleasesOnlyPostReservation() {
        val before = CommunityReplyLedger(setOf("123", "456"), setOf(now, now - 1_000))
        val after = releaseCommunityReplyAttempt(before, "123")
        assertEquals(setOf("456"), after.attempted)
        assertEquals(before.timestamps, after.timestamps)
    }

    @Test fun explicitReservationResetPreservesDailyReplyCount() {
        val before = CommunityReplyLedger(setOf("123", "456"), setOf(now, now - 1_000))
        val after = resetCommunityReplyAttempt(before, "123")
        assertEquals(setOf("456"), after.attempted)
        assertEquals(before.timestamps, after.timestamps)
    }

    @Test fun rollingWindowPrunesOldEntriesAndKeepsRecentEntries() {
        val values = setOf(now - COMMUNITY_REPLY_DAY_MILLIS - 1, now - 1, now, -1)
        assertEquals(setOf(now - 1, now), pruneCommunityReplyTimestamps(values, now))
    }

    @Test fun dailyLimitIsTwentyReservationsWithinRollingWindow() {
        val twenty = (0 until COMMUNITY_REPLY_DAILY_CAP).map { now - it * 60_000L }.toSet()
        val recent = pruneCommunityReplyTimestamps(twenty, now)
        assertEquals(20, recent.size)
        assertTrue(recent.size >= COMMUNITY_REPLY_DAILY_CAP)
        assertFalse(pruneCommunityReplyTimestamps(setOf(now - COMMUNITY_REPLY_DAY_MILLIS - 1), now).size >= COMMUNITY_REPLY_DAILY_CAP)
    }
}
