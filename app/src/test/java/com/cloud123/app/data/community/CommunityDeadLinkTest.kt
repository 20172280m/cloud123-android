package com.cloud123.app.data.community

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class CommunityDeadLinkTest {
    @Test fun shareKeyIsHashedWithoutIncludingAnyOtherLinkData() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            shareKeyHash("abc"),
        )
        assertEquals(64, shareKeyHash("abc_123-XYZ").length)
    }

    @Test fun classifiesOnlyDefinitiveExpiredDeletedAndMissingErrors() {
        assertEquals(DeadLinkErrorType.EXPIRED, classifyDeadLinkError("分享已过期", 0))
        assertEquals(DeadLinkErrorType.DELETED, classifyDeadLinkError("链接已被删除", 0))
        assertEquals(DeadLinkErrorType.NOT_FOUND, classifyDeadLinkError("share not found", 0))
        assertEquals(DeadLinkErrorType.NOT_FOUND, classifyDeadLinkError("request failed", 404))
        assertNull(classifyDeadLinkError("网络连接失败", 0))
        assertNull(classifyDeadLinkError("验证码错误", 200))
        assertNull(classifyDeadLinkError("登录失败：链接已删除", 404))
        assertNull(classifyDeadLinkError("无法连接到服务器：分享已过期", 0))
        assertNull(classifyDeadLinkError("resource temporarily unavailable", 0))
    }

    @Test fun authTransientAndServerErrorsAreNeverReportedAsDead() {
        listOf(401, 403, 408, 429, 500, 503).forEach { code ->
            assertNull(classifyDeadLinkError("分享已过期", code))
        }
        assertNull(classifyDeadLinkError("请求过于频繁", 400))
        assertNull(classifyDeadLinkError("permission denied", 0))
    }

    @Test fun parsesOnlyRequestedValidStatusesAndDeduplicatesByThreadAndLink() {
        val hash = "a".repeat(64)
        val payload = """
            {"items":[
              {"tid":"123","reports":3,"lastReportedAt":1730000000000,"linkHashPrefix":"${hash.take(16)}","status":"suspected_dead"},
              {"tid":"123","reports":4,"lastReportedAt":1730000001000,"linkHashPrefix":"${"b".repeat(16)}","status":"suspected_dead"},
              {"tid":"999","reports":9,"lastReportedAt":1730000002000,"linkHashPrefix":"${hash.take(16)}","status":"suspected_dead"},
              {"tid":"456","reports":1,"lastReportedAt":1730000003000,"linkHashPrefix":"bad","status":"suspected_dead"},
              {"tid":"456","reports":5,"lastReportedAt":1730000003000,"linkHash":"$hash","status":"suspected_dead"},
              {"tid":"456","reports":{},"lastReportedAt":1730000003000,"linkHashPrefix":[],"status":{}}
            ]}
        """.trimIndent()

        val statuses = parseCommunityDeadLinkStatuses(payload, setOf("123", "456"))

        assertEquals(2, statuses.size)
        val newest = statuses.single { it.linkHashPrefix == "b".repeat(16) }
        assertEquals("123", newest.tid)
        assertEquals(4, newest.reports)
        assertEquals(1730000001000L, newest.lastReportedAt)
    }

    @Test fun onlyMatchingCurrentLinkHashCanClearACommunityWarning() {
        val hash = "c".repeat(64)
        val status = CommunityDeadLinkStatus("123", 3, 1730000000000L, hash.take(16))

        assertTrue(shouldClearDeadLink(status, hash))
        assertFalse(shouldClearDeadLink(status, "d".repeat(64)))
        assertFalse(shouldClearDeadLink(null, hash))
    }

    @Test fun deadLinkReportsAreLimitedToInfoOrRootDirectoryStage() {
        assertTrue(shouldReportDeadLinkFromDirectory(0L))
        assertFalse(shouldReportDeadLinkFromDirectory(1L))
        assertFalse(shouldReportDeadLinkFromDirectory(12345L))
    }

    @Test fun changedThreadLinkFindsOnlyOldHashesForLaterVerifiedTransfer() {
        val old = "c".repeat(64)
        val current = "d".repeat(64)
        val otherThread = "e".repeat(64)
        val statuses = listOf(
            CommunityDeadLinkStatus("123", 2, 10, old.take(16)),
            CommunityDeadLinkStatus("123", 2, 11, current.take(16)),
            CommunityDeadLinkStatus("456", 2, 12, otherThread.take(16)),
        )

        assertEquals(listOf(old.take(16)), replacedDeadLinkHashPrefixes(statuses, "123", current))
        assertTrue(replacedDeadLinkHashPrefixes(statuses, "123", "invalid").isEmpty())
    }

    @Test fun tidsAreBoundedAndValidatedBeforeSending() {
        assertEquals(listOf("123", "456"), normalizeCommunityDeadLinkTids(listOf("123", "123", "456")))
        assertEquals(listOf("123"), normalizeCommunityDeadLinkTids(List(100) { "123" }))
        assertTrue(normalizeCommunityDeadLinkTids(emptyList()).isEmpty())
        assertTrue(runCatching { normalizeCommunityDeadLinkTids(listOf("bad")) }.isFailure)
        assertTrue(runCatching { normalizeCommunityDeadLinkTids(listOf("1".repeat(21))) }.isFailure)
        assertEquals(50, normalizeCommunityDeadLinkTids((1..51).map(Int::toString)).size)
    }

    @Test fun formatsLastReportDateInUtc() {
        assertEquals("2024-01-02", formatCommunityDeadLinkDate(Instant.parse("2024-01-02T00:00:00Z").toEpochMilli()))
    }
}